from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, StringConstraints
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db.database import Relationship
from app.modules.auth.router import CurrentSession, Database

router = APIRouter()


class NewRelationship(BaseModel):
    display_name: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=64)]
    kind: Literal["other", "ideal_self"] = "other"


def owned(db: Session, user_id: int, rid: int) -> Relationship:
    row = db.scalar(select(Relationship).where(
        Relationship.id == rid, Relationship.owner_id == user_id
    ))
    if row is None:
        raise HTTPException(404, "找不到这段关系")
    return row


def public(row: Relationship) -> dict:
    return {"id": row.id, "display_name": row.display_name, "kind": row.kind}


@router.get("/relationships")
def relationships(db: Database, session: CurrentSession):
    rows = db.scalars(select(Relationship).where(
        Relationship.owner_id == session.user_id
    ).order_by(Relationship.id))
    return {"items": [public(row) for row in rows]}


@router.post("/relationships")
def create_relationship(data: NewRelationship, db: Database, session: CurrentSession):
    row = Relationship(owner_id=session.user_id, **data.model_dump())
    db.add(row)
    db.commit()
    return public(row)
