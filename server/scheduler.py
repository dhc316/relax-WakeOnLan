"""Local-time cron matching and server-side Wake-on-LAN scheduling."""

import logging
import re
from calendar import monthrange
from dataclasses import dataclass
from datetime import datetime, timedelta
from functools import lru_cache
from threading import Event, Thread

from . import wol
from .config import get_lan_interfaces
from .models import APIError, WakeRequest
from .storage import Store

_log = logging.getLogger(__name__)
_PART = re.compile(r"(\*|[0-9]+(?:-[0-9]+)?)(?:/([0-9]+))?")


def _field(text: str, low: int, high: int) -> tuple[int, ...]:
    values = set()
    for part in text.split(","):
        match = _PART.fullmatch(part)
        if not match:
            raise ValueError("Invalid cron field")
        base, raw_step = match.groups()
        step = int(raw_step or "1")
        if base == "*":
            start, end = low, high
        elif "-" in base:
            start, end = map(int, base.split("-"))
        elif raw_step is None:
            start = end = int(base)
        else:
            raise ValueError("Cron steps require * or a range")
        if not low <= start <= end <= high or not 1 <= step <= high - low + 1:
            raise ValueError("Cron value or step out of range")
        values.update(range(start, end + 1, step))
    return tuple(sorted(values))


@dataclass(frozen=True)
class _Cron:
    minutes: tuple[int, ...]
    hours: tuple[int, ...]
    days: tuple[int, ...]
    months: tuple[int, ...]
    weekdays: frozenset[int]
    either_day: bool

    def matches_day(self, when: datetime) -> bool:
        if when.month not in self.months:
            return False
        dom = when.day in self.days
        dow = (when.weekday() + 1) % 7 in self.weekdays
        # Traditional cron matches either day field when both are restricted.
        return (dom or dow) if self.either_day else (dom and dow)


@lru_cache(maxsize=256)
def _parse(expr: str) -> _Cron:
    fields = expr.split()
    if len(fields) != 5:
        raise ValueError("Cron requires minute hour day month weekday")
    minute, hour, dom, month, dow = fields
    days = _field(dom, 1, 31)
    months = _field(month, 1, 12)
    # Leap day is possible, even if it is outside the next 366 days.
    if not any(days[0] <= monthrange(2000, m)[1] for m in months):
        raise ValueError("Day does not exist in selected months")
    return _Cron(_field(minute, 0, 59), _field(hour, 0, 23), days, months,
                 frozenset(d % 7 for d in _field(dow, 0, 7)),
                 "*" not in dom and "*" not in dow)


def validate_cron(expr: str) -> str:
    if not isinstance(expr, str):
        raise ValueError("Expected a cron string")
    normalized = " ".join(expr.split())
    _parse(normalized)
    return normalized


class NoRunInWindow(ValueError):
    """A valid expression has no occurrence in the search window."""


def next_run_after(expr: str, after: datetime | None = None) -> datetime:
    """Find a strictly later minute, retaining the input's wall clock/time zone."""
    cron = _parse(expr)
    start = after if after is not None else datetime.now()
    limit = start + timedelta(days=366)
    day = start.replace(hour=0, minute=0, second=0, microsecond=0)
    while day <= limit:
        if cron.matches_day(day):
            for hour in cron.hours:
                if day.date() == start.date() and hour < start.hour:
                    continue
                for minute in cron.minutes:
                    candidate = day.replace(hour=hour, minute=minute)
                    if start < candidate <= limit:
                        # A spring-forward gap is not a runnable wall-clock minute.
                        if datetime.fromtimestamp(candidate.timestamp(), candidate.tzinfo) == candidate:
                            return candidate if after is not None else candidate.astimezone()
        day += timedelta(days=1)
    raise NoRunInWindow("No matching cron minute within 366 days")


def schedule_response(schedule: dict) -> dict:
    next_run = None
    if schedule["enabled"]:
        after = datetime.now()
        # February 29 can be up to eight years away across a non-leap century.
        for _ in range(8):
            try:
                next_run = next_run_after(schedule["cron"], after).astimezone().isoformat()
                break
            except NoRunInWindow:
                after += timedelta(days=366)
    return {**schedule, "next_run_at": next_run}


class WakeScheduler:
    def __init__(self, store: Store):
        self.store = store
        self._stop = Event()
        self._thread: Thread | None = None

    def start(self):
        if self._thread and self._thread.is_alive():
            return
        self._stop.clear()
        self._thread = Thread(target=self._loop, name="wake-scheduler", daemon=True)
        self._thread.start()

    def stop(self):
        self._stop.set()
        if self._thread:
            self._thread.join()
            self._thread = None

    def _loop(self):
        while not self._stop.is_set():
            try:
                self.tick_once()
            except Exception:
                _log.exception("Could not read wake schedules")
            self._stop.wait(15)

    def tick_once(self, now: datetime | None = None):
        now = now or datetime.now().astimezone()
        for schedule in self.store.schedules():
            if not schedule["enabled"]:
                continue
            try:
                cron = _parse(schedule["cron"])
                if now.minute in cron.minutes and now.hour in cron.hours and cron.matches_day(now):
                    self._wake(schedule, now)
            except Exception:
                _log.exception("Scheduled wake failed for %s", schedule["id"])

    def run_schedule_now(self, schedule_id: str) -> dict:
        schedule = self.store.get_schedule(schedule_id)
        sent = self._wake(schedule, datetime.now().astimezone(), manual=True)
        current = self.store.get_schedule(schedule_id)
        if not sent:
            raise APIError(500, "INTERNAL_ERROR", "Failed to send Wake-on-LAN packet")
        return {"ok": True, "schedule": schedule_response(current), "packets_sent": sent}

    def _wake(self, schedule: dict, now: datetime, *, manual: bool = False) -> int:
        run_at = now.isoformat()
        if not manual and (schedule["last_run_at"] or "")[:16] >= run_at[:16]:
            return 0
        request = WakeRequest(mac=schedule["mac"], ip=schedule["ip"], port=schedule["port"],
                              device_id=schedule["device_id"], device_name=schedule["name"],
                              repeat=self.store.settings()["default_repeat"])
        if manual:
            self.store.begin_manual_run(schedule["id"], run_at)
        elif not self.store.claim_schedule_run(schedule, run_at):
            return 0
        try:
            result = wol.send_wol(request.mac, request.ip, request.port, request.repeat,
                                  interfaces=get_lan_interfaces())
            sent = result["packets_sent"]
            message = f"已通过服务端发送 {sent} 个魔术包"
        except (OSError, ValueError):
            sent = 0
            message = "Failed to send Wake-on-LAN packet"
        self.store.record_wake(request, sent > 0, message)
        self.store.mark_schedule_run(schedule["id"], run_at, "ok" if sent else "error", message)
        return sent
