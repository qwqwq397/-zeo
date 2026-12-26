from typing import Annotated

from fastapi import APIRouter
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator
from sqlalchemy.orm import Session

from app.db.database import begin_change
from app.db.garden import Profile
from app.modules.auth.router import CurrentSession, Database
from app.modules.relationships.router import owned

router = APIRouter(prefix="/profiles")
Trait = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=80)]


class Portrait(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True)
    emoji: str = Field(default="", max_length=64)
    outfit: str = Field(default="", max_length=64)
    bio: str = Field(default="", max_length=3000)
    ideal: str = Field(default="", max_length=2000)
    strengths: list[Trait] = Field(default_factory=list, max_length=32)
    growth: list[Trait] = Field(default_factory=list, max_length=32)

    @field_validator("strengths", "growth")
    @classmethod
    def unique_tags(cls, tags: list[str]) -> list[str]:
        return list(dict.fromkeys(tags))


def read_profile(db: Session, uid: int, subject: int) -> dict:
    record = db.get(Profile, (uid, subject))
    return record.details if record else Portrait().model_dump()


@router.get("/{subject}")
def profile(subject: int, db: Database, session: CurrentSession):
    if subject != 0:
        owned(db, session.user_id, subject)
    return read_profile(db, session.user_id, subject)


@router.post("/{subject}")
def write_profile(subject: int, data: Portrait, db: Database, session: CurrentSession):
    begin_change(db)
    if subject != 0:
        owned(db, session.user_id, subject)
    values = data.model_dump()
    db.merge(Profile(user_id=session.user_id, subject=subject, details=values))
    db.commit()
    return values
