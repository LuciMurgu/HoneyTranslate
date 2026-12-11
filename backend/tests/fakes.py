"""A stand-in for anthropic.Anthropic so tests run offline and free."""

from types import SimpleNamespace
from typing import ClassVar

from honey_core.music import CatalogMatch
from honey_core.schema import EmotionalState, ModelOutput, MusicIdeas, SongIdea


def make_output(**overrides) -> ModelOutput:
    base = dict(
        summary="She feels ignored because plans were cancelled twice this week.",
        key_points=["Plans were cancelled twice", "She wants more reliability"],
        intensity=7,
        intensity_reason="Repeated capital letters and several exclamation marks.",
        emotional_state=EmotionalState(
            primary="hurt",
            secondary=["frustrated", "lonely"],
            description="She seems hurt and frustrated, and may feel unimportant.",
        ),
        mentions_safety_concern=False,
        language="en",
        music_ideas=MusicIdeas(
            message_song=[
                SongIdea(title="Invented Song", artist="Nobody", why="Made up."),
                SongIdea(title="Someone Like You", artist="Adele", why="A song about longing."),
            ],
            after_song=[
                SongIdea(title="Holocene", artist="Bon Iver", why="A slow, reflective song."),
            ],
        ),
    )
    base.update(overrides)
    return ModelOutput(**base)


class FakeClient:
    def __init__(self, output=None, stop_reason="end_turn", model="claude-opus-5-5"):
        self.calls = []
        self._output = output if output is not None else make_output()
        self._stop_reason = stop_reason
        self._model = model
        self.beta = SimpleNamespace(messages=SimpleNamespace(parse=self._parse))

    def _parse(self, **kwargs):
        self.calls.append(kwargs)
        return SimpleNamespace(
            stop_reason=self._stop_reason,
            parsed_output=None if self._stop_reason == "refusal" else self._output,
            model=self._model,
        )


class FakeCatalog:
    """Knows a few real songs; everything else 'does not exist'."""

    SONGS: ClassVar[dict] = {
        ("someone like you", "adele"): CatalogMatch("Someone Like You", "Adele", "2011", "https://musicbrainz.org/recording/a", "a"),
        ("holocene", "bon iver"): CatalogMatch("Holocene", "Bon Iver", "2011", "https://musicbrainz.org/recording/b"),
    }

    def __init__(self, fail=False):
        self.lookups = []
        self.fail = fail

    def find(self, title, artist):
        from honey_core.music import normalize

        self.lookups.append((title, artist))
        if self.fail:
            raise ConnectionError("catalog down")
        return self.SONGS.get((normalize(title), normalize(artist)))
