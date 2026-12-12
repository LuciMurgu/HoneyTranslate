from honey_core import Message, Summarizer, SummaryRequest
from honey_core.music import Candidate, CatalogMatch, MatchContext, pick_songs
from honey_core.prompt import render_conversation
from honey_core.schema import MusicIdeas, Taste
from honey_core.taste import FEEL_MIRROR_FLOOR, TasteRanker, allowed, mirror_floor
from tests.fakes import FakeCatalog, FakeClient, idea, make_output


def cand(title, artist, valence=0.0, arousal=0.0, year="2000"):
    return Candidate(
        idea(title=title, artist=artist, valence=valence, arousal=arousal),
        CatalogMatch(title=title, artist=artist, year=year, source_url="x"),
    )


def ctx(taste):
    return MatchContext(intensity=7, primary_emotion="hurt", secondary_emotions=(), language="en", taste=taste)


def test_taste_cleans_names_and_caps_lists_instead_of_failing():
    t = Taste(
        artists=["Adele", "  Bon   Iver ", "<b>x</b>", "adele", "Sigur Rós", "AC/DC", "Ke$ha", "Queen", "Extra"],
        message_vibes={"ache": 7, "love": -1},
        mirror_floor=-3,
    )
    assert t.artists == ["Adele", "Bon Iver", "Sigur Rós", "AC/DC", "Ke$ha"]
    assert t.message_vibes == {"ache": 2.0, "love": 0.0}
    assert t.mirror_floor == -1.0
    assert Taste().is_empty and not t.is_empty


def test_mirror_floor_has_a_hard_limit_even_for_feel_it():
    assert mirror_floor(None) == -0.6
    assert mirror_floor(Taste(after_goal="feel")) == FEEL_MIRROR_FLOOR
    assert mirror_floor(Taste(mirror_floor=-1.0)) == -0.85
    assert mirror_floor(Taste(mirror_floor=-0.3)) == -0.3


def test_too_dark_message_songs_and_avoided_artists_are_skipped():
    dark = idea(title="Hurt", artist="Johnny Cash", valence=-0.9)
    assert not allowed("message_song", dark, None)
    assert not allowed("after_song", dark, None)  # "Calm me" has its own, lighter floor
    assert not allowed("after_song", idea(title="Yellow", artist="Coldplay"), Taste(avoid_artists=["coldplay"]))


def test_after_goal_reorders_the_afterwards_song():
    calm = cand("Holocene", "Bon Iver", valence=0.1, arousal=-0.7)
    lift = cand("Here Comes the Sun", "The Beatles", valence=0.7, arousal=0.1)
    order = [calm, lift]
    assert TasteRanker().rank("after_song", order, ctx(Taste(after_goal="lift")))[0] is lift
    assert TasteRanker().rank("after_song", order, ctx(Taste(after_goal="calm")))[0] is calm


def test_era_and_loved_artists_win_ties_and_claude_order_breaks_the_rest():
    a = cand("Song A", "Artist A", year="2015")
    b = cand("Song B", "Artist B", year="2016")
    assert TasteRanker().rank("message_song", [a, b], ctx(Taste()))[0] is a
    assert TasteRanker().rank("message_song", [a, b], ctx(Taste(era="2010s", artists=["artist b"])))[0] is b
    old = cand("Song C", "Artist C", year="1994")
    assert TasteRanker().rank("message_song", [a, old], ctx(Taste(era="1990s")))[0] is old


def test_house_default_leans_to_music_from_before_2010():
    new = cand("New", "X", year="2018")
    old = cand("Old", "Y", year="1997")
    assert TasteRanker().rank("message_song", [new, old], ctx(Taste(after_goal="calm")))[0] is old
    # A listener whose era is the 2010s gets their era instead.
    assert TasteRanker().rank("message_song", [new, old], ctx(Taste(era="2010s")))[0] is new


def test_learned_vibe_weights_steer_the_pick():
    tender = cand("Tender", "X", valence=0.7, arousal=0.1)  # love
    heated = cand("Heated", "Y", valence=-0.2, arousal=0.8)  # heat
    likes_heat = Taste(message_vibes={"heat": 2.0, "love": 0.3})
    assert TasteRanker().rank("message_song", [tender, heated], ctx(likes_heat))[0] is heated


def test_taste_goes_to_claude_as_a_data_block_and_is_used_for_ranking():
    client = FakeClient(
        output=make_output(
            music_ideas=MusicIdeas(
                message_song=[idea(title="Someone Like You", artist="Adele", valence=-0.5)],
                after_song=[
                    idea(title="Holocene", artist="Bon Iver", valence=0.1, arousal=-0.7),
                    idea(title="Here Comes the Sun", artist="The Beatles", valence=0.7, arousal=0.1),
                ],
            )
        )
    )
    req = SummaryRequest(
        messages=[Message(text="You cancelled AGAIN!!")],
        taste=Taste(era="1990s", artists=["Massive Attack"], after_goal="lift"),
    )
    result = Summarizer(client=client, music_catalog=FakeCatalog()).summarize(req)
    prompt = client.calls[0]["messages"][0]["content"]
    assert "<listener_taste>" in prompt and "Massive Attack" in prompt and "lift them gently" in prompt
    assert result.music.after_song.title == "Here Comes the Sun"


def test_without_taste_the_floor_still_applies():
    ideas = MusicIdeas(
        message_song=[idea(title="Hurt", artist="Johnny Cash", valence=-0.95),
                      idea(title="Someone Like You", artist="Adele", valence=-0.5)],
        after_song=[],
    )
    catalog = FakeCatalog()
    picks = pick_songs(catalog, ideas, keep=lambda s, i: allowed(s, i, None))
    assert picks.message_song.title == "Someone Like You"
    assert ("Hurt", "Johnny Cash") not in catalog.lookups


def test_prompt_block_without_taste_only_carries_the_floor():
    text = render_conversation([Message(text="hi")], None, None)
    assert "<listener_taste>\nLowest valence for message_song: -0.60\n</listener_taste>" in text


def test_check_in_states_pull_the_afterwards_song_toward_the_listener():
    from honey_core.schema import ReaderState
    from honey_core.taste import intensity_band, reader_target

    assert [intensity_band(i) for i in (0, 3, 4, 6, 7, 10)] == ["low", "low", "mid", "mid", "high", "high"]
    shaken = Taste(reader_states={"high": ReaderState(valence=-0.8, arousal=0.9)})
    assert reader_target(shaken, 8) == ((-0.8 + 0.2) / 2, (0.9 - 0.5) / 2)
    assert reader_target(shaken, 2) is None  # nothing known for low-intensity messages
    assert not shaken.is_empty
    assert ReaderState(valence=5, arousal=-5).model_dump() == {"valence": 1.0, "arousal": -1.0}

    # For a wound-up listener, a song that starts near them beats an instantly sleepy one.
    near = cand("Near", "A", valence=-0.3, arousal=0.2)
    sleepy = cand("Sleepy", "B", valence=0.6, arousal=-0.9)
    ranked = TasteRanker().rank("after_song", [sleepy, near], ctx(shaken))
    assert ranked[0].idea.title == "Near"
    # Without check-in data Claude's order stands.
    ranked = TasteRanker().rank("after_song", [sleepy, near], ctx(Taste(era="2000s")))
    assert ranked[0].idea.title == "Sleepy"


def test_artists_they_listen_to_count_less_than_loved_ones():
    a = cand("Song A", "Artist A", year="2015")
    b = cand("Song B", "Artist B", year="2016")
    c = cand("Song C", "Artist C", year="2016")
    assert TasteRanker().rank("message_song", [a, b], ctx(Taste(listens_to=["Artist B"])))[0] is b
    both = Taste(artists=["Artist C"], listens_to=["Artist B"])
    assert TasteRanker().rank("message_song", [a, b, c], ctx(both))[0] is c
    t = Taste(listens_to=[f"Band {i}" for i in range(14)] + ["<script>"])
    assert len(t.listens_to) == 10 and not t.is_empty


def test_listened_artists_reach_claude_as_data():
    from honey_core.prompt import render_taste

    block = render_taste(Taste(listens_to=["Massive Attack", "Sade"]), -0.6)
    assert "Artists they often listen to: Massive Attack; Sade" in block


def test_calm_me_must_be_settled_for_every_listener():
    from honey_core.taste import CALM_MIN_VALENCE

    settled = idea(title="Holocene", artist="Bon Iver", valence=0.1, arousal=-0.7)
    sad = idea(title="The Night We Met", artist="Lord Huron", valence=-0.6, arousal=-0.3)
    loud = idea(title="Fix You", artist="Coldplay", valence=0.0, arousal=0.5)
    assert allowed("after_song", settled, None)
    assert not allowed("after_song", sad, None)
    assert not allowed("after_song", loud, None)
    # "Let me feel it first" accepts a little more darkness, "lift me" a little more energy.
    wistful = idea(title="Wistful", artist="X", valence=-0.45, arousal=-0.4)
    assert -0.45 < CALM_MIN_VALENCE and not allowed("after_song", wistful, None)
    assert allowed("after_song", wistful, Taste(after_goal="feel"))
    warm = idea(title="Warm", artist="Y", valence=0.6, arousal=0.3)
    assert not allowed("after_song", warm, None)
    assert allowed("after_song", warm, Taste(after_goal="lift"))
    # The mirror slot keeps its own floor and no energy limit.
    assert allowed("message_song", loud, None)


def test_unsettled_calm_ideas_fall_back_to_the_hand_checked_list():
    ideas = MusicIdeas(
        message_song=[idea(title="Someone Like You", artist="Adele", valence=-0.5)],
        after_song=[idea(title="The Night We Met", artist="Lord Huron", valence=-0.6, arousal=-0.3)],
    )
    picks = pick_songs(FakeCatalog(), ideas, keep=lambda s, i: allowed(s, i, None), fill=True)
    assert picks.after_song.title != "The Night We Met"
    assert picks.after_song.valence >= -0.3 and picks.after_song.arousal <= 0.2
