from honey_core.guardrails import contains_advice, strip_advice


def test_detects_english_advice():
    assert contains_advice("You should apologize to her tonight.")
    assert contains_advice("It might help to give him some space.")
    assert contains_advice("I recommend replying calmly.")


def test_detects_romanian_advice():
    assert contains_advice("Ar trebui să îi răspunzi mai repede.")
    assert contains_advice("Îți recomand să o suni.")


def test_keeps_neutral_description():
    assert not contains_advice("He seems frustrated about the cancelled dinner.")
    assert not contains_advice("Ea pare supărată din cauza întârzierii.")


def test_keeps_sender_attributed_requests():
    # Reporting what the sender asked for is summary, not advice.
    assert not contains_advice("She says you should call more often.")
    assert not contains_advice("El vrea să îi răspunzi mai repede, spune că trebuie să vorbiți.")


def test_strip_removes_only_advice_sentences():
    text = "He is upset about the bill. You should split it evenly. He wants to talk."
    clean, changed = strip_advice(text)
    assert changed
    assert clean == "He is upset about the bill. He wants to talk."


def test_emotion_words_do_not_excuse_advice():
    # "feels" is not attribution: the advice after it must still be caught.
    assert contains_advice("She feels hurt; you should apologize.")
    assert contains_advice("You should call. She says so.")
    assert not contains_advice("\"You must apologize\", he wrote.")


def test_more_advice_phrasings():
    assert contains_advice("Maybe you could call her tonight.")
    assert contains_advice("It would be a good idea to wait until morning.")
    assert contains_advice("Ar fi bine să îi scrii mâine.")


def test_semicolon_clause_is_stripped_alone():
    clean, changed = strip_advice("She is hurt; you should apologize. She wants to talk.")
    assert changed and clean == "She is hurt; She wants to talk."
