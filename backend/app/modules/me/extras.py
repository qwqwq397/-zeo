"""Bounded, editable character parameters. Never store a photo or raw landmarks here."""

import re
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Path, Query, Response
from pydantic import (
    BaseModel, ConfigDict, Field, StringConstraints, field_validator, model_serializer, model_validator,
)

from app.db.frames import ProfileExtras
from app.modules.auth.router import CurrentSession, Database, resume_change
from app.modules.relationships.router import owned

router = APIRouter(prefix="/profile-extras")
Subject = Annotated[int, Path(ge=0, le=2**63 - 1)]
Part = Annotated[int, Field(ge=0, le=31)]
Proportion = Annotated[int, Field(ge=1, le=5)]
Name = Annotated[str, StringConstraints(min_length=1, max_length=80)]
Code = Annotated[str, StringConstraints(max_length=80)]
Adjustment = Annotated[int, Field(ge=-100, le=100)]
Level = Annotated[int, Field(ge=0, le=100)]
Rgb = Annotated[int, Field(ge=0, le=0xFFFFFF)]
HairSide = Annotated[list[Level], Field(min_length=8, max_length=8)]
V2_FIELDS = frozenset({"fine", "locks", "skinRgb", "hairRgb", "topRgb", "motif", "pose"})


class CharacterInput(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)


class FineFace(CharacterInput):
    """Artistic controls, never the detector's face mesh."""
    faceWidth: Adjustment = 0
    jaw: Adjustment = 0
    chin: Adjustment = 0
    eyeSize: Adjustment = 0
    eyeOpen: Adjustment = 0
    eyeGap: Adjustment = 0
    eyeTilt: Adjustment = 0
    browHeight: Adjustment = 0
    browTilt: Adjustment = 0
    noseWidth: Adjustment = 0
    noseLength: Adjustment = 0
    mouthWidth: Adjustment = 0
    lip: Adjustment = 0


class HairShape(CharacterInput):
    crown: Level
    left: HairSide
    right: HairSide
    fringe: list[Level] = Field(min_length=7, max_length=7)


class Look(CharacterInput):
    version: int = Field(default=1, ge=1, le=2)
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
    fine: FineFace | None = None
    locks: HairShape | None = None
    skinRgb: Rgb | None = None
    hairRgb: Rgb | None = None
    topRgb: Rgb | None = None
    motif: Annotated[str, StringConstraints(strip_whitespace=False, pattern=r"^(?:[01]{64})?$")] = ""
    pose: int = Field(default=0, ge=0, le=2)

    @model_validator(mode="after")
    def check_format(self):
        if self.version == 1 and any(
            getattr(self, key) != Look.model_fields[key].default for key in V2_FIELDS
        ):
            raise ValueError("custom character features require version 2")
        return self

    @model_serializer(mode="wrap")
    def serialize_look(self, handler):
        values = handler(self)
        # Match Android's EncodeDefault.NEVER. A named outfit must never
        # carry even placeholder face, hair or pose properties.
        for key in V2_FIELDS:
            if values.get(key) == Look.model_fields[key].default:
                values.pop(key, None)
        return values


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
        for outfit in self.wardrobe.values():
            if (outfit.fine is not None or outfit.locks is not None or outfit.skinRgb is not None
                    or outfit.hairRgb is not None or outfit.pose):
                raise ValueError("wardrobe cannot store facial features, hair or pose")
        return self


class SaveExtras(Extras):
    base_revision: int = Field(ge=0, le=2**63 - 1)


def preserve_legacy_edits(data: SaveExtras, previous: dict) -> None:
    """Older Android clients copy the version number but discard unknown fields.

    Keep the previous refinements when they send back a legacy-shaped look.
    A v2 editor can explicitly replace or clear any of them using look_version=2.
    """
    def preserve(look: Look, old: dict) -> Look:
        if old.get("version") != 2 or V2_FIELDS.intersection(look.model_fields_set):
            return look
        features = {key: old[key] for key in V2_FIELDS if key in old}
        return Look.model_validate({**look.model_dump(), **features, "version": 2})

    avatar = previous.get("avatar") or {}
    if data.avatar is not None:
        data.avatar = preserve(data.avatar, avatar)
    elif avatar.get("version") == 2:
        data.avatar = Look.model_validate(avatar)
        if data.avatar.propTagId and not any(t.id == data.avatar.propTagId for t in data.tags):
            data.avatar.propTagId = ""
            data.avatar.prop = ""
    wardrobe = previous.get("wardrobe", {})
    if "wardrobe" not in data.model_fields_set:
        data.wardrobe = {name: Look.model_validate(old) for name, old in wardrobe.items()
                         if old.get("version") == 2}
    else:
        data.wardrobe = {name: preserve(outfit, wardrobe.get(name, {}))
                         for name, outfit in data.wardrobe.items()}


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
def save_extras(subject: Subject, data: SaveExtras, db: Database, session: CurrentSession,
                look_version: Annotated[int, Query(ge=1, le=2)] = 1):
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
    elif look_version == 1:
        preserve_legacy_edits(data, row.details)
    row.details = data.model_dump(exclude={"base_revision"})
    row.revision = revision + 1
    db.commit()
    return {"revision": row.revision, **row.details}
