import httpx

from honey_core import Message, Summarizer, SummaryRequest
from honey_core.music import (
    Candidate,
    MatchContext,
    MusicBrainzCatalog,
    artists_match,
    normalize,
    pick_songs,
    titles_match,
)
from honey_core.schema import MusicIdeas, SongIdea
from tests.fakes import FakeCatalog, FakeClient, idea, make_output

REQ = SummaryRequest(messages=[Message(text="You cancelled AGAIN!! Do I even matter?")])


def test_normalize_handles_remasters_accents_and_feat():
    assert normalize("Don’t Stop Me Now (Remastered 2011)") == "dont stop me now"
    assert normalize("Beyoncé feat. Jay-Z") == "beyonce"
    assert titles_match("Chasing cars", "Chasing Cars - Live") is False
    assert artists_match("Simon & Garfunkel", "Simon and Garfunkel")
    assert artists_match("The Beatles", "Beatles")
    assert not artists_match("Adele", "Coldplay")


def test_invented_songs_are_skipped_and_real_ones_kept():
    catalog = FakeCatalog()
    result = Summarizer(client=FakeClient(), music_catalog=catalog).summarize(REQ)
    m = result.music
    assert m is not None and "not advice" in m.note
    assert (m.message_song.title, m.message_song.artist) == ("Chasing Cars", "Adele")
    assert m.after_song.title == "Holocene"
    assert m.message_song.spotify_url == "https://open.spotify.com/search/Chasing%20Cars%20Adele"
    assert m.message_song.youtube_music_url.endswith("q=Chasing+Cars+Adele")
    assert ("Invented Song", "Nobody") in catalog.lookups


def test_no_music_without_catalog_or_when_turned_off():
    assert Summarizer(client=FakeClient()).summarize(REQ).music is None
    off = REQ.model_copy(update={"include_music": False})
    catalog = FakeCatalog()
    assert Summarizer(client=FakeClient(), music_catalog=catalog).summarize(off).music is None
    assert catalog.lookups == []


def test_no_music_next_to_safety_concern():
    client = FakeClient(output=make_output(mentions_safety_concern=True))
    catalog = FakeCatalog()
    assert Summarizer(client=client, music_catalog=catalog).summarize(REQ).music is None
    assert catalog.lookups == []


def test_catalog_failure_never_breaks_the_summary():
    result = Summarizer(client=FakeClient(), music_catalog=FakeCatalog(fail=True)).summarize(REQ)
    # The summary still arrives, and every choice still has a (hand-checked) song.
    assert result.summary and result.music is not None
    assert result.music.message_songs and result.music.gentle_songs and result.music.calm_songs


def test_advice_in_why_is_removed():
    ideas = MusicIdeas(
        message_song=[idea(title="Holocene", artist="Bon Iver", why="Quiet and wide. You should play it loud.")],
        after_song=[],
    )
    picks = pick_songs(FakeCatalog(), ideas)
    assert picks.message_song.why == "Quiet and wide."
    assert picks.after_song is None


def test_same_song_not_picked_twice():
    same = idea(title="Holocene", artist="Bon Iver", why="Calm.")
    picks = pick_songs(FakeCatalog(), MusicIdeas(message_song=[same], after_song=[same]))
    assert picks.message_song and picks.after_song is None


def test_romanian_note():
    result = Summarizer(client=FakeClient(output=make_output(language="ro")), music_catalog=FakeCatalog()).summarize(REQ)
    assert result.music.note.startswith("Melodii")


def _mb_response(request: httpx.Request) -> httpx.Response:
    assert request.headers["User-Agent"].startswith("HoneyTranslate/")
    assert 'recording:"Chasing Cars" AND artist:"Adele"' in request.url.params["query"]
    return httpx.Response(200, json={"recordings": [
        {"id": "live", "score": 100, "title": "Chasing Cars", "first-release-date": "2011-11-28",
         "artist-credit": [{"name": "Adele", "joinphrase": ""}]},
        {"id": "orig", "score": 100, "title": "Chasing Cars", "first-release-date": "2011-01-24",
         "artist-credit": [{"name": "Adele", "joinphrase": ""}]},
        {"id": "cover", "score": 95, "title": "Chasing Cars",
         "artist-credit": [{"name": "Some Cover Band", "joinphrase": ""}]},
    ]})


def test_musicbrainz_picks_original_recording_and_caches():
    calls = []

    def handler(request):
        calls.append(request)
        return _mb_response(request)

    http = httpx.Client(base_url="https://mb.test/ws/2", transport=httpx.MockTransport(handler),
                        headers={"User-Agent": "HoneyTranslate/test"})
    catalog = MusicBrainzCatalog(client=http, min_interval=0)
    match = catalog.find("Chasing Cars", "Adele")
    assert match.source_url.endswith("/recording/orig") and match.year == "2011"
    assert match.recording_id == "orig"
    assert catalog.find("chasing cars", "ADELE") == match
    assert len(calls) == 1


def test_musicbrainz_rejects_wrong_artist():
    def handler(request):
        return httpx.Response(200, json={"recordings": [
            {"id": "x", "score": 90, "title": "Yesterday",
             "artist-credit": [{"name": "Somebody Else", "joinphrase": ""}]}]})

    http = httpx.Client(base_url="https://mb.test/ws/2", transport=httpx.MockTransport(handler))
    assert MusicBrainzCatalog(client=http, min_interval=0).find("Yesterday", "The Beatles") is None


class CalmestLast:
    """A stand-in ranker: reverses Claude's order and records what it saw."""

    def __init__(self):
        self.seen = []

    def rank(self, slot, candidates, context):
        self.seen.append((slot, [c.match.title for c in candidates], context))
        return list(reversed(candidates))


def test_ranker_sees_all_verified_candidates_and_decides_order():
    ideas = MusicIdeas(
        message_song=[
            idea(title="Chasing Cars", artist="Adele", why="Longing."),
            idea(title="Fake", artist="Nobody", why="x"),
            idea(title="Holocene", artist="Bon Iver", why="Wide."),
        ],
        after_song=[],
    )
    ranker = CalmestLast()
    ctx = MatchContext(intensity=7, primary_emotion="hurt", secondary_emotions=(), language="en")
    picks = pick_songs(FakeCatalog(), ideas, ranker=ranker, context=ctx)
    assert picks.message_song.title == "Holocene"
    assert ranker.seen[0][1] == ["Chasing Cars", "Holocene"]
    assert ranker.seen[0][2].intensity == 7


def test_broken_ranker_falls_back_to_model_order():
    class Broken:
        def rank(self, slot, candidates, context):
            raise RuntimeError("model not loaded")

    ctx = MatchContext(intensity=3, primary_emotion="calm", secondary_emotions=(), language="en")
    picks = pick_songs(FakeCatalog(), make_output().music_ideas, ranker=Broken(), context=ctx)
    assert picks.message_song.title == "Chasing Cars"


def test_summarizer_passes_context_to_ranker():
    ranker = CalmestLast()
    Summarizer(client=FakeClient(), music_catalog=FakeCatalog(), song_ranker=ranker).summarize(REQ)
    slots = {slot for slot, _, _ in ranker.seen}
    assert slots == {"message_song", "after_song"}
    assert all(isinstance(ctx, MatchContext) and ctx.primary_emotion == "hurt" for _, _, ctx in ranker.seen)
    assert Candidate  # exported for ranker authors


def test_vibe_profile_maps_the_mood_plane():
    from honey_core.music import VIBE_ANCHORS, vibe_profile

    for name, (v, a) in VIBE_ANCHORS.items():
        peak, mix = vibe_profile(v, a)
        assert peak == name
        assert abs(sum(mix.values()) - 1) < 0.02
    peak, mix = vibe_profile(0.0, 0.0)
    assert max(mix.values()) < 0.6  # the middle of the plane is a blend, not one vibe


def test_pick_carries_vibe_translation_and_arc():
    picks = pick_songs(FakeCatalog(), make_output().music_ideas)
    song = picks.message_song
    assert song.vibe == "ache" and set(song.vibe_mix) == {"love", "heat", "ache", "balance"}
    assert song.translation == "A song about missing someone."
    assert [p.part for p in song.arc] == ["intro", "chorus", "outro"]
    assert song.arc_source == "estimated"


def test_translation_never_carries_quotes_or_advice():
    from honey_core.music import clean_translation

    assert clean_translation('About "never letting go" of someone.') == "About never letting go of someone."
    assert clean_translation("About love. You should call her.") == "About love."
    assert len(clean_translation("word " * 80)) <= 140


def test_one_point_arc_is_dropped_and_values_clamped():
    from honey_core.schema import ArcPoint

    i = idea("Holocene", "Bon Iver", arc=[ArcPoint(part="all", energy=5, warmth=-9)], valence=3)
    assert i.arc[0].energy == 1.0 and i.arc[0].warmth == -1.0 and i.valence == 1.0
    picks = pick_songs(FakeCatalog(), MusicIdeas(message_song=[i], after_song=[]))
    assert picks.message_song.arc == []


def test_a_few_songs_per_manner_without_repeats():
    real = FakeCatalog()
    ideas = MusicIdeas(
        message_song=[idea("Chasing Cars", "Adele"), idea("Invented Song", "Nobody")],
        gentle_song=[idea("Chasing Cars", "Adele"), idea("Holocene", "Bon Iver")],
        after_song=[idea("Holocene", "Bon Iver")],
    )
    picks = pick_songs(real, ideas)
    assert [s.title for s in picks.message_songs] == ["Chasing Cars"]
    assert picks.message_song.title == "Chasing Cars"
    # The gentle list never repeats a song already in "As it is".
    assert [s.title for s in picks.gentle_songs] == ["Holocene"]
    # And the calm afterwards song is not a repeat of either list.
    assert picks.after_song is None


def test_too_dark_gentle_songs_are_skipped():
    from honey_core.taste import allowed

    assert not allowed("gentle_song", idea("Dark", "X", valence=-0.95), None)
    assert not allowed("after_song", idea("Dark", "X", valence=-0.95), None)


def test_fill_gives_every_choice_a_song_when_the_catalog_is_down():
    ideas = MusicIdeas(
        message_song=[idea(title="Unknown A", artist="Nobody", valence=-0.3, arousal=0.8)],
        gentle_song=[idea(title="Unknown B", artist="Nobody")],
        after_song=[idea(title="Unknown C", artist="Nobody")],
    )
    picks = pick_songs(FakeCatalog(fail=True), ideas, fill=True)
    assert picks.message_songs and picks.gentle_songs and picks.calm_songs
    titles = [p.title for p in picks.message_songs + picks.gentle_songs + picks.calm_songs]
    assert len(titles) == len(set(titles))
    # A heated message gets a heated known song first.
    assert picks.message_songs[0].vibe == "heat"
    assert picks.after_song is picks.calm_songs[0] or picks.after_song == picks.calm_songs[0]


def test_fill_speaks_romanian_and_respects_taste_filter():
    ideas = MusicIdeas(message_song=[], gentle_song=[], after_song=[])
    picks = pick_songs(FakeCatalog(fail=True), ideas, language="ro", fill=True,
                       keep=lambda slot, i: i.title != "Holocene")
    assert all("Holocene" != p.title for p in picks.calm_songs)
    assert "ă" in picks.calm_songs[0].translation or "ș" in picks.calm_songs[0].translation or "î" in picks.calm_songs[0].translation


def test_stray_translation_is_dropped():
    from honey_core.music import clean_translation
    assert clean_translation("x") == ""
    assert clean_translation("Feeling unstoppable and on top of the world.") != ""


def test_musicbrainz_busy_is_retried_once():
    import httpx
    from honey_core.music import MusicBrainzCatalog

    calls = []

    def handler(request):
        calls.append(1)
        if len(calls) == 1:
            return httpx.Response(503)
        return httpx.Response(200, json={"recordings": [{
            "id": "r1", "score": 100, "title": "Holocene", "first-release-date": "2011-06-17",
            "artist-credit": [{"name": "Bon Iver"}]}]})

    client = httpx.Client(base_url="https://mb.test/ws/2", transport=httpx.MockTransport(handler))
    cat = MusicBrainzCatalog(client=client, min_interval=0)
    match = cat.find("Holocene", "Bon Iver")
    assert match and match.title == "Holocene" and len(calls) == 2


def _deezer(handler):
    import httpx
    from honey_core.music import DeezerCatalog
    return DeezerCatalog(client=httpx.Client(base_url="https://dz.test", transport=httpx.MockTransport(handler)))


def test_deezer_finds_a_real_song_and_rejects_a_made_up_one():
    import httpx

    def handler(request):
        q = request.url.params["q"]
        if "Holocene" in q:
            return httpx.Response(200, json={"data": [
                {"id": 1, "title": "Holocene", "title_short": "Holocene", "link": "https://www.deezer.com/track/1",
                 "artist": {"name": "Bon Iver"}}]})
        return httpx.Response(200, json={"data": [
            {"id": 2, "title": "Something Else", "artist": {"name": "Other"}}]})

    cat = _deezer(handler)
    m = cat.find("Holocene", "Bon Iver")
    assert m and m.title == "Holocene" and "deezer.com" in m.source_url
    assert cat.find("Invented Song", "Nobody Real") is None


def test_chain_asks_the_next_catalog_only_when_one_fails():
    import httpx
    from honey_core.music import ChainCatalog

    down = _deezer(lambda r: httpx.Response(200, json={"error": {"type": "Exception", "message": "Quota limit exceeded"}}))
    chain = ChainCatalog(down, FakeCatalog())
    assert chain.find("Holocene", "Bon Iver").title == "Holocene"
    # Deezer saying "not found" is an answer, not a failure: the next catalog isn't asked.
    empty = _deezer(lambda r: httpx.Response(200, json={"data": []}))
    assert ChainCatalog(empty, FakeCatalog()).find("Holocene", "Bon Iver") is None


def test_deezer_keeps_the_version_listeners_play_most():
    import httpx

    def handler(request):
        return httpx.Response(200, json={"data": [
            {"id": 1, "title": "Supermarket Flowers (live at Taratata)", "title_short": "Supermarket Flowers",
             "rank": 90000, "artist": {"name": "Ed Sheeran"}},
            {"id": 2, "title": "Supermarket Flowers", "title_short": "Supermarket Flowers",
             "rank": 780000, "artist": {"name": "Ed Sheeran"}}]})

    m = _deezer(handler).find("Supermarket Flowers", "Ed Sheeran")
    assert m.popularity == 780000 and m.source_url.endswith("/2")


def test_well_loved_songs_come_before_ones_few_people_play():
    from honey_core.music import CatalogMatch

    class Ranked:
        ranks = {"deep cut": 20000, "classic": 800000, "hit": 650000, "another": 500000}

        def find(self, title, artist):
            return CatalogMatch(title, artist, None, "https://dz/x", popularity=self.ranks[title.lower()])

    ideas = MusicIdeas(
        message_song=[idea(title="Deep Cut", artist="A"), idea(title="Classic", artist="B"),
                      idea(title="Hit", artist="C"), idea(title="Another", artist="D")],
        after_song=[],
    )
    picks = pick_songs(Ranked(), ideas)
    assert [p.title for p in picks.message_songs] == ["Classic", "Hit", "Another"]
    assert picks.message_songs[0].popularity == 800000


def test_feel_it_backup_follows_the_message_not_an_unconfirmed_song():
    # A hurt message whose first song idea was a warm one the catalog could not confirm.
    ideas = MusicIdeas(
        message_song=[idea(title="Unknown Love Song", artist="Nobody", valence=0.8, arousal=0.0)],
        after_song=[],
    )
    hurt = MatchContext(intensity=6, primary_emotion="hurt", secondary_emotions=("lonely",), language="en",
                        message_point=(-0.6, -0.2))
    picks = pick_songs(FakeCatalog(), ideas, context=hurt, fill=True)
    assert picks.message_song.vibe == "ache"
    # The emotion words alone are enough when the summary gave no numbers.
    words = MatchContext(intensity=6, primary_emotion="tristețe", secondary_emotions=(), language="ro")
    assert pick_songs(FakeCatalog(), ideas, context=words, fill=True).message_song.vibe == "ache"
    # With nothing known about the message, Claude's first idea still decides.
    assert pick_songs(FakeCatalog(), ideas, fill=True).message_song.vibe == "love"


def test_summarizer_hands_the_messages_own_reading_to_the_ranker():
    from honey_core.schema import EmotionalState

    ranker = CalmestLast()
    out = make_output(emotional_state=EmotionalState(primary="hurt", secondary=[], description="Seems hurt.",
                                                     valence=-0.6, arousal=-0.1))
    Summarizer(client=FakeClient(output=out), music_catalog=FakeCatalog(), song_ranker=ranker).summarize(REQ)
    assert all(ctx.message_point == (-0.6, -0.1) for _, _, ctx in ranker.seen)
    # Out-of-range numbers from the model are clamped.
    assert EmotionalState(primary="x", secondary=[], description="", valence=3, arousal=-2).valence == 1.0


def test_songs_about_a_relationship_ending_are_never_offered():
    from honey_core.music import is_verdict

    assert is_verdict("Someone Like You") and is_verdict("The Night We Met") and is_verdict("Fix You (Live)")
    assert not is_verdict("Everybody Hurts")
    ideas = MusicIdeas(
        message_song=[idea(title="Someone Like You", artist="Adele"), idea(title="Chasing Cars", artist="Adele")],
        gentle_song=[idea(title="Fix You", artist="Coldplay")],
        after_song=[idea(title="The Night We Met", artist="Lord Huron", valence=0.0, arousal=-0.5)],
    )
    picks = pick_songs(FakeCatalog(), ideas, fill=True)
    every = picks.message_songs + picks.gentle_songs + picks.calm_songs
    assert every and not any(is_verdict(s.title) for s in every)
    assert picks.message_song.title == "Chasing Cars"


def test_backup_songs_are_never_verdicts_and_vary_between_messages():
    from honey_core.music import FALLBACK, fallback_picks, is_verdict

    for table in FALLBACK.values():
        for rows in table.values():
            assert not any(is_verdict(r[0]) for r in rows)
    firsts = {fallback_picks("after_song", "balance", "en", [], seed=s)[0].title for s in range(10)}
    assert len(firsts) > 1
    # The same message keeps the same backups.
    assert fallback_picks("message_song", "ache", "en", [], seed=7) == fallback_picks("message_song", "ache", "en", [], seed=7)


def test_prompt_rules_out_verdict_songs():
    from honey_core.prompt import SYSTEM_PROMPT

    assert "verdict on the relationship" in SYSTEM_PROMPT and "Fix You" in SYSTEM_PROMPT
