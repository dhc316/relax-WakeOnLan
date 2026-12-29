"""Validation shared by storage, HTTP routes and network helpers."""

import re
from datetime import UTC, datetime
from ipaddress import IPv4Address
from typing import Annotated

from pydantic import (AfterValidator, BaseModel, ConfigDict, Field, StringConstraints,
                      field_validator, model_validator)


def now_iso() -> str:
    return datetime.now(UTC).isoformat()


class APIError(Exception):
    def __init__(self, status: int, code: str, message: str):
        super().__init__(message)
        self.status = status
        self.code = code


def error_envelope(code: str, message: str) -> dict:
    return {"error": {"code": code, "message": message}}


_MAC = re.compile(
    r"[0-9a-f]{12}|[0-9a-f]{2}([:.-])[0-9a-f]{2}(?:\1[0-9a-f]{2}){4}"
    r"|[0-9a-f]{4}(?:\.[0-9a-f]{4}){2}", re.IGNORECASE | re.ASCII
)


def normalize_mac(raw: str) -> str:
    if not isinstance(raw, str) or not _MAC.fullmatch(raw.strip()):
        raise ValueError("Invalid MAC address")
    return bytes.fromhex(re.sub(r"[:.-]", "", raw.strip())).hex(":").upper()


def validate_ipv4(value: str) -> str:
    return str(IPv4Address(value.strip()))


def optional_ip(value: str) -> str:
    return validate_ipv4(value) if value.strip() else ""


Mac = Annotated[str, AfterValidator(normalize_mac)]
IP = Annotated[str, AfterValidator(optional_ip)]
Port = Annotated[int, Field(ge=1, le=65535)]
Repeat = Annotated[int, Field(ge=1, le=10)]
Name = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1)]
Password = Annotated[str, Field(min_length=4)]


class RequestModel(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")


class Setup(RequestModel):
    password: Password


class Login(RequestModel):
    password: str | None = None
    api_key: str | None = None

    @model_validator(mode="after")
    def one_credential(self):
        if (self.password is None) == (self.api_key is None):
            raise ValueError("Supply password or api_key")
        return self


class ChangePassword(RequestModel):
    current_password: str
    new_password: Password


class WakeRequest(RequestModel):
    mac: Mac
    ip: IP | None = None
    port: Port = 9
    repeat: Repeat = 3
    device_id: str | None = None
    device_name: str | None = None


class DeviceCreate(RequestModel):
    name: Name
    mac: Mac
    ip: IP = ""
    port: Port = 9
    note: str = ""
    favorite: bool = False


class DeviceUpdate(RequestModel):
    name: Name | None = None
    mac: Mac | None = None
    ip: IP | None = None
    port: Port | None = None
    note: str | None = None
    favorite: bool | None = None

    @field_validator("*")
    @classmethod
    def reject_explicit_nulls(cls, value):
        if value is None:
            raise ValueError("Device fields may not be null")
        return value


class Settings(RequestModel):
    default_broadcast: Annotated[str, AfterValidator(validate_ipv4)]
    default_port: Port
    default_repeat: Repeat


class ProbeRequest(RequestModel):
    ip: IP
    ports: list[Port] | None = Field(default=None, max_length=12)
    timeout: float = Field(default=1.2, ge=0.2, le=5.0)
