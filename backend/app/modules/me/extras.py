"""Bounded, editable character parameters. Never store a photo or raw landmarks here."""

import re
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Path, Response
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator, model_validator

from app.db.frames import ProfileExtras
from app.modules.auth.router import CurrentSession, Database, resume_change
from app.modules.relationships.router import owned

router = APIRouter(prefix="/profile-extras")
Subject = Annotated[int, Path(ge=0, le=2**63 - 1)]
Part = Annotated[int, Field(ge=0, le=31)]
Proportion = Annotated[int, Field(ge=1, le=5)]
Name = Annotated[str, StringConstraints(min_length=1, max_length=80)]
Code = Annotated[str, StringConstraints(max_length=80)]


class CharacterInput(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)


class Look(CharacterInput):
    version: int = Field(default=1, ge=1, le=1)
    style: Literal["illustration", "manga", "chibi", "emoji"]
    face: Part = 0
    eyes: Part = 0
    brows: Part = 0
    hair: Part = 0
    expression: Part = 0
    skin: Part = 0
    hairColor: Part = 0
    top: Part = 0
    bottom: Part = 0
    jacket: Part = 0
    shoes: Part = 0
    hat: Part = 0
    glasses: Part = 0
    color: Part = 0
    pantsColor: Part = 0
    heightStep: Proportion = 3
    widthStep: Proportion = 3
    prop: Literal["", "camera", "book", "coffee"] = ""
    propTagId: str = Field(default="", max_length=128)
    emoji: str = Field(default="🐰", min_length=1, max_length=64)


class FrameTag(CharacterInput):
    id: str = Field(min_length=1, max_length=128)
    label: Name
    category: Literal["custom", "interest", "trait", "slang", "skill"] = "custom"
    source: Literal["custom", "library", "quiz", "legacy"] = "custom"
    perspective: Literal["self", "observed", "told", "unsure", "ideal"] = "self"
    pinned: bool = False
    topic: Code = ""
    axis: Code = ""
    side: Code = ""
    note: str = Field(default="", max_length=500)
    quizVersion: int = Field(default=0, ge=0, le=2**31 - 1)

    @field_validator("label", mode="before")
    @classmethod
    def without_hash(cls, value):
        return re.sub(r"^[#＃\s]+", "", value) if isinstance(value, str) else value


class Extras(CharacterInput):
    avatar: Look | None = None
    wardrobe: dict[Name, Look] = Field(default_factory=dict, max_length=6)
    tags: list[FrameTag] = Field(default_factory=list, max_length=32)
    inspiration: bool = False

    @field_validator("wardrobe", mode="before")
    @classmethod
    def distinct_outfits(cls, value):
        # Pydantic would silently merge different outfit keys after trimming.
        if isinstance(value, dict) and len({name.strip() for name in value}) != len(value):
            raise ValueError("duplicate outfit name")
        return value

    @model_validator(mode="after")
    def check_links(self):
        ids = {tag.id for tag in self.tags}
        if len(self.tags) != len(ids) or len(self.tags) != len({t.label for t in self.tags}):
            raise ValueError("duplicate tag")
        if sum(tag.pinned for tag in self.tags) > 2:
            raise ValueError("too many pinned tags")
        if self.avatar and self.avatar.propTagId and self.avatar.propTagId not in ids:
            raise ValueError("missing prop tag")
        if any(style.propTagId for style in self.wardrobe.values()):
            raise ValueError("wardrobe cannot reference live tags")
        return self


class SaveExtras(Extras):
    base_revision: int = Field(ge=0, le=2**63 - 1)


@router.get("/{subject}")
def read_extras(subject: Subject, response: Response, db: Database, session: CurrentSession):
    response.headers["Cache-Control"] = "private, no-store"
    if subject:
        owned(db, session.user_id, subject)
    row = db.get(ProfileExtras, (session.user_id, subject))
    if row is None:
        return {"revision": 0, **Extras().model_dump()}
    return {"revision": row.revision, **row.details}


@router.post("/{subject}")
def save_extras(subject: Subject, data: SaveExtras, db: Database, session: CurrentSession):
    resume_change(db, session)
    person = owned(db, session.user_id, subject) if subject else None
    if data.inspiration and (not person or person.kind != "other"):
        raise HTTPException(422, "仅能为在意的人设置榜样标记")
    row = db.get(ProfileExtras, (session.user_id, subject))
    revision = row.revision if row else 0
    if data.base_revision != revision:
        raise HTTPException(409, "画像已在别处修改，请重新加载后再保存")
    if row is None:
        row = ProfileExtras(user_id=session.user_id, subject=subject)
        db.add(row)
    row.details = data.model_dump(exclude={"base_revision"})
    row.revision = revision + 1
    db.commit()
    return {"revision": row.revision, **row.details}
