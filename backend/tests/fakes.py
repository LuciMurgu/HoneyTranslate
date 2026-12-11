"""A stand-in for anthropic.Anthropic so tests run offline and free."""

from types import SimpleNamespace

from honey_core.schema import EmotionalState, ModelOutput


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
