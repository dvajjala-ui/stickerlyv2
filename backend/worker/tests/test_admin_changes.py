"""What an admin just changed on a picture stays, also when a slow run of the factory still has that picture in hand.

The admin leaves a picture alone while a run has it on loan (admin/src/api/sources.ts `apply`). A run that needs longer
than the loan (10 to 15 minutes) used to write its result over the admin's answer, because `update_source` looked only
at the id.
"""
from __future__ import annotations

from datetime import timedelta

import httpx
import pytest
from test_analyze import StubAI, add_source
from test_supabase_store import make

from stickerworker.pipeline import analyze, prescreen
from stickerworker.store import LocalStore
from stickerworker.timeutil import iso, utcnow

ANSWERS = {"reject": {"status": "rejected", "locked_until": None},
           "read again": {"status": "screened", "attempts": 0, "last_error": None, "locked_until": None}}


class Clock:
    def __init__(self) -> None:
        self.at = utcnow()

    def __call__(self):
        return self.at

    def later(self, minutes: int) -> None:
        self.at += timedelta(minutes=minutes)


class Admin:
    """The admin in its own connection, with the rule of `apply`: never a picture that is on loan or taken down."""

    def __init__(self, store: LocalStore, clock: Clock) -> None:
        self.db, self.clock = LocalStore(store.root, now=clock).db, clock

    def answers(self, source: str, answer: str) -> bool:
        fields = ANSWERS[answer]
        with self.db:
            return self.db.execute(
                f"update source_images set {', '.join(f'{key} = ?' for key in fields)} where id = ? and status != "
                "'taken_down' and (locked_until is null or locked_until < ?)",
                (*fields.values(), source, iso(self.clock()))).rowcount == 1

    def takes_down(self, source: str) -> None:  # the take_down call does not look at the loan
        with self.db:
            self.db.execute("update source_images set status = 'taken_down' where id = ?", (source,))


@pytest.fixture
def clock(store, ctx) -> Clock:
    clock = Clock()
    store._now = ctx.now = clock
    return clock


def test_a_slow_first_check_does_not_undo_the_admins_no(ctx, store, clock, monkeypatch):
    first, second = add_source(store, 1, 5.0), add_source(store, 2, 5.0)
    for at, source in enumerate((first, second)):
        store.update_source(source, {"status": "new", "collected_at": iso(clock() + timedelta(seconds=at))})
    admin, screen = Admin(store, clock), prescreen.screen

    def slow(ctx, row, *rest):
        if row["id"] == first:
            assert not admin.answers(second, "reject")  # still on loan
            clock.later(11)
            assert admin.answers(second, "reject")
        return screen(ctx, row, *rest)

    monkeypatch.setattr(prescreen, "screen", slow)
    prescreen.run(ctx, 10)
    assert store.source(first)["status"] == "screened"
    assert store.source(second)["status"] == "rejected"


@pytest.mark.parametrize(("answer", "status"), [("reject", "rejected"), ("read again", "screened")])
def test_a_slow_reading_does_not_undo_the_admins_answer(ctx, store, clock, answer, status):
    source, admin = add_source(store, 1, 5.0), Admin(store, clock)

    class Slow(StubAI):
        def analyze(self, items, categories, protected):
            clock.later(16)
            assert admin.answers(source, answer)
            return super().analyze(items, categories, protected)

    ctx.ai = Slow()
    analyze.run(ctx, 1)
    row = store.source(source)
    assert row["status"] == status and row["analysis"] is None


def test_a_takedown_during_the_reading_stays(ctx, store, clock):
    source, admin = add_source(store, 1, 5.0), Admin(store, clock)

    class Meanwhile(StubAI):
        def analyze(self, items, categories, protected):
            admin.takes_down(source)
            return super().analyze(items, categories, protected)

    ctx.ai = Meanwhile()
    analyze.run(ctx, 1)
    assert store.source(source)["status"] == "taken_down"


def test_a_picture_another_run_took_over_is_left_to_that_run(store, clock):
    source = add_source(store, 1, 5.0)
    other = LocalStore(store.root, now=clock)
    (mine,) = store.claim_sources("screened", "analyzing", 1, 900)
    clock.later(16)
    assert other.reclaim_stale("analyzing", "screened") == 1
    (theirs,) = other.claim_sources("screened", "analyzing", 1, 900)
    assert (theirs["status"], theirs["attempts"]) == (mine["status"], mine["attempts"])  # only the loan's end differs
    store.update_source(source, {"status": "failed", "locked_until": None})
    assert store.source(source)["status"] == "analyzing"
    other.update_source(source, {"status": "analyzed", "locked_until": None})
    assert store.source(source)["status"] == "analyzed"


LOAN = {"id": "a", "attempts": 1, "status": "analyzing", "locked_until": "2026-12-31T10:15:00.123456+00:00"}


def test_the_live_store_saves_a_loaned_picture_only_as_it_was_loaned():
    store, seen = make(lambda request: httpx.Response(200, json=[LOAN]))
    store.claim_sources("screened", "analyzing", 1, 900)
    store.update_source("a", {"analysis": {}})
    store.update_source("a", {"status": "analyzed", "locked_until": None})
    store.update_source("a", {"prescreen": {}})  # handed back above: this run has no loan on it any more
    kept, saved, plain = (dict(request.url.params) for request in seen[1:])
    for params in (kept, saved):
        assert (params["id"], params["status"]) == ("eq.a", "eq.analyzing")
        assert params["locked_until"] == "eq.2026-12-31T10:15:00.123456+00:00"
    assert plain == {"id": "eq.a"}


def test_a_picture_claimed_by_score_or_by_itself_is_on_loan_too():
    store, seen = make(lambda request: httpx.Response(200, json=[LOAN]))
    store.claim_sources("screened", "analyzing", 1, 900, by_score=True)
    store.update_source("a", {"status": "analyzed", "locked_until": None})
    store.claim_row(LOAN, "screened", "analyzing", 900)
    store.update_source("a", {"status": "analyzed", "locked_until": None})
    assert ["status" in seen[at].url.params and "locked_until" in seen[at].url.params for at in (2, 4)] == [True, True]


def test_the_live_store_says_when_it_leaves_a_picture_alone(capsys):
    store, _ = make(lambda request: httpx.Response(200, json=[LOAN] if request.method == "POST" else []))
    store.claim_sources("screened", "analyzing", 1, 900)
    store.update_source("a", {"status": "analyzed", "locked_until": None})
    assert "a was changed" in capsys.readouterr().err


def test_a_forgotten_loan_is_only_taken_back_while_it_is_still_forgotten():
    def handler(request):
        if request.method == "GET":
            return httpx.Response(200, json=[{"id": "a", "attempts": 2}, {"id": "b", "attempts": 1}])
        return httpx.Response(200, json=[{"id": "a"}] if request.url.params["id"] == "eq.a" else [])
    store, seen = make(handler)
    assert store.reclaim_stale("analyzing", "screened") == 1  # an admin answered b in between
    for request in seen[1:]:
        assert request.url.params["status"] == "eq.analyzing" and request.url.params["locked_until"].startswith("lt.")
