_Last updated: 12 December 2026_

Honey Translate ("the app") is made by Machine Learning Algorithm (MLA) ("we"), the data
controller for the app and for this website. Our company identifiers and registered office are
listed at the bottom of every page of honeytranslate.com. This policy explains what happens to your
data when you use the app or visit the website. Contact: murgu.lucian.a@gmail.com.

## The short version

- Messages you share with the app are sent to our server and to Anthropic's Claude AI to be
  summarized. **We don't store your messages.**
- You can also share an exported WhatsApp chat (read on your phone) or **screenshots** of a
  chat. Screenshots are sent to our server and to Anthropic's Claude AI once, to read the
  messages in them and summarize them. **We don't store the screenshots.**
- Summaries stay **on your phone** for 7 days, then they're deleted. You can delete them sooner.
- Your music taste (for song picks) stays **on your phone**. A small part of it travels with
  each summary request so the songs fit you, and our server doesn't keep it.
- Learning from your listening is optional, off by default, and has two parts you turn on
  separately: **Connect YouTube** (your liked music and playlists) and **What you play** (the
  artist of songs playing in your music apps). Only artist names are kept, **on your phone**.
- The "How did this land?" check-in is optional. Your answers stay **on your phone**; only an average
  per message intensity travels with summary requests to pick the song for afterwards.
- Pulse from a watch (through Health Connect) is optional and off by default. Readings stay **on your
  phone** and are **never sent** to us, the AI, or anyone else.
- We don't have accounts, we don't sell data, and we don't show ads. (YouTube's player, if you
  tap Play on a song, may show YouTube's own ads.)
- "Hear this message as music" is optional and only runs when you ask for a song. For an
  instrumental, the music service gets a short description in fixed music words (style, tempo, key,
  mood), never your messages, names or the summary. For a song **with words** (only after you say
  OK in a pop-up), the words are written from the AI summary kept on your phone, not from the
  messages: the summary goes to Anthropic to write the lyrics, and only the finished lyrics go to
  Google to sing them. Songs contain none of the sender's words unless you turn on "Use words from
  the message" (off by default, personal use only, see below). The song is kept **on your phone** with its summary and deleted with it.
- Summaries and songs are AI-generated, may be wrong, and are never advice.

## What we process and why

| Data | When | Why | Kept |
|---|---|---|---|
| Message text and the sender's display name | When you share or paste messages, or when automatic summaries are on and a long message burst arrives in a chat app you picked | To create the summary | Not stored. It's processed in memory and discarded once the summary is returned. |
| Screenshots of a chat you share to the app | Only when you share them | To read the messages in them and create the summary | Not stored. Sent once to our server and Anthropic, processed in memory and discarded. |
| An exported WhatsApp chat (.txt or .zip) you share to the app | Only when you share it | To pick out the recent long messages to summarize | Read on your phone. Only the selected message text is sent, as above. |
| AI summaries | After each summary | So you can reread recent summaries | On your phone only, deleted after 7 days or when you delete them in Settings. |
| Your music taste: the answers you give (what music should do after a hard message, a music era, up to 5 artists) and what the app learns from your thumbs up/down and from which songs you open | Answers: only if you fill them in (you can skip). Learning: when you rate or open a song | To pick songs that fit you | On your phone only, until you tap "Forget my taste" in Settings or uninstall. With each summary request the app sends a short version: the answers, up to 5 liked and 10 avoided artist names, and a few numbers per music mood. The server uses it in memory to choose songs and doesn't store or log it. Turn "Songs that fit you" off in Settings and nothing about your taste is sent. |
| Artists from your YouTube likes and playlists | Only if you tap **Connect YouTube** in Settings (Learn from your listening), agree, and allow read-only access on Google's screen. Read again only when you tap Refresh. | To pick songs that fit you | The app reads your liked videos (up to 200) and the first 50 videos of up to 10 of your own playlists, directly from YouTube to your phone, keeps only music videos, and saves **only the artists' names** with a count, on your phone. Video titles, watch history, comments, subscriptions and account details are not read or not kept. Up to 10 of the most frequent artist names (together with "What you play" below) go with summary requests, to our server and to Anthropic, which use them in memory and don't store them. Our server never receives your Google account or access token. **Disconnect** deletes the names and revokes the app's access at Google; "Forget my taste" deletes the names. |
| Artists of songs you play in music apps ("What you play") | Only if you turn on **What you play** in Settings and allow Android's notification access. Only from known music apps (for example Spotify, YouTube Music, Apple Music, Deezer, Tidal, SoundCloud), and from the YouTube app only for official artist "Topic" channels. Podcasts and anything over 15 minutes are skipped. | To pick songs that fit you | After about 30 seconds of a song the artist's name is added to your music taste **on your phone**, with a weight that fades over about two months. Song titles are held in memory only, to avoid counting a song twice, and never saved. Sent the same way as the YouTube artists above (up to 10 names in total). Turning it off deletes what it learned. |
| Check-in answers ("How did this land?": I'm okay, Tense, Heavy or Overwhelmed) | Only if you tap one under a summary. You can turn the question off in Settings (Your music). | To pick an afterwards song that starts close to how you feel and leads somewhere calmer | On your phone, with the summary (deleted after 7 days) and as running averages per message intensity (low, medium, high) in your music taste. With summary requests the app sends only those averages, two numbers per intensity, and only once you've answered at least twice. The server uses them in memory and doesn't store or log them. They're not sent to the AI. "Forget my taste" or turning "Songs that fit you" off stops this. |
| Heart rate and heart rate variability, read from Health Connect | Only if you turn on Pulse in Settings and allow access in Health Connect. Read only while the app is open: from 10 minutes before to 20 minutes after a message arrived, for 10 minutes after you open a suggested song, and your 3-day average heart rate for comparison | To show you how your pulse moved around a message and while you listened | **On your phone only**, stored with the summary it belongs to and deleted with it after 7 days. Never sent to our server, Anthropic or anyone else. Never used for advertising, credit, insurance or employment decisions, and never sold. Turning Pulse off deletes every reading and returns the app's access to Health Connect. |
| A song made from a summary ("Hear this message as music") | Only when you tap Create (or Make another) under a summary | To play you a short AI-made instrumental in the mood of the message | The app sends our server numbers and choices: the message intensity (0-10), the summary's emotion words (such as "hurt" or "tired"), the vibe and style you picked, and, if "Songs that fit you" is on, your music era, what music should do after a hard message and your check-in average for that intensity. The server turns them into a short music description made only of fixed words (for example "Instrumental piano piece, D minor, 68 BPM, opens melancholic, resolves into a calm ending") and sends only that to Stability AI. The emotion words are only looked up in a table and are never passed on. Our server doesn't store the request or the song. The song is saved **on your phone** with its summary and deleted with it (after 7 days, or when you delete the summary). |
| A song with words (same feature, after you tap "Sing it" in the one-time pop-up; turn it off in Settings > Your music) | When you ask for a song and words are on | To sing a short song that retells the message | In addition to the above, the app sends the AI summary kept on your phone, its key points, and a short AI description of how the sender writes (for example "short, tired sentences"; it is checked so it never copies their words). No words of the sender are sent unless you turned on "Use words from the message". The names of the sender and yours are sent only so our server can remove them from the lyrics. Our server asks Anthropic's Claude to write short lyrics, removes any line with a name, number or advice, and sends only the finished lyrics and the fixed-word music description to Google's Lyria. Nothing is stored on our server. The lyrics and the song are saved **on your phone** with the summary and deleted with it. |
| "Use words from the message" (off by default; you turn it on in a song's Change sheet or Settings > Your music, after agreeing that it's your choice and the songs are for your personal use) | While it's on, for each new summary, and when you make a song | So a song can include a phrase or two the sender actually wrote | When summarizing, the AI also picks up to two short phrases from the sender's messages (names, places, numbers, contact details, insults and anything about danger left out; our server checks again). They're kept **on your phone** with that summary for its 7 days, nothing more of the messages. When you make a song with words, they go with the summary to Anthropic to write the lyrics, and may appear in the lyrics that go to Google to be sung. Songs made this way are marked "personal use". Turning the option off deletes every kept phrase. |
| An anonymous install token | The first time the app contacts the server | To apply fair-use limits and block abuse. It's a random ID, not linked to you, your phone number or your Google account. | On your phone, and checked by the server on each request. The server doesn't keep a list of tokens. |
| Summary reports | Only if you tap "Report this summary" | To find and fix bad or harmful summaries | The summary you saw, its intensity and emotion, and your optional note. No messages and no install token. Kept up to 12 months. |
| Technical request data (IP address, time, status code) | On each request | Security and keeping the service running | In our hosting provider's logs, up to 30 days. Message content is never logged. |

**Automatic summaries** are off by default. They only work after you turn them on and grant
Android's notification access. The app then reads notifications from the chat apps you tick,
but only keeps messages from **the people you choose** (by the name your phone shows for them,
or their number), unless you switch on "Everyone". Messages from anyone else are ignored the
moment they arrive: nothing is buffered or sent. Only the display names of the last few such
senders (never their messages) are kept on your phone, so you can add them with one tap; they are
deleted when you turn automatic summaries off. You can also pick someone with Android's contact
picker; the app then reads only that one contact's name, keeps it on your phone, and never reads
your contact list. Group chats are skipped, and only long message
bursts from chosen people are sent for summarizing. Short messages are dropped from memory
without being sent. The app never keeps the text of your messages: "Read the original" opens
the chat app itself. If a summary can't be made (for example, no connection), the text
stays in the app's memory only, so you can tap Retry; it is never written to storage and is gone
when you retry, dismiss it, turn automatic summaries off or the app closes.

**Health Connect data.** The use of information received from Health Connect adheres to the Health
Connect Permissions policy, including the Limited Use requirements. The app asks only to *read* heart
rate and heart rate variability, never to write health data, never reads in the background, and only
uses the data to show it back to you. Pulse is a description of how activated your body was, not a
reading of your emotions and not a medical measurement. You can see and remove the app's access at any
time in Health Connect (Android settings > Security and privacy > Privacy > Health Connect, or the
Health Connect app on Android 13 and older).

## Who else processes data

- **Anthropic** (Claude API) produces the summaries. It receives the message text and sender
  name (and, if you set them, your music era, artist names, up to 10 artists you often listen to
  and what music should do afterwards, to suggest songs), and processes them under its commercial API terms. Anthropic does not use API data
  to train its models. See https://www.anthropic.com/legal/privacy.
- **Google Cloud** hosts our server (Cloud Run), which is where the request logs above are kept.
- **MusicBrainz**: to check that a suggested song exists, our server sends only the song title and
  artist. Never your messages.
- **YouTube (Google)**: when you tap **Play** on a suggested song, our server asks the YouTube
  Data API for a video of that song, sending only the song title and artist. The song then plays
  in YouTube's embedded player inside the app (privacy-enhanced mode). While it loads and plays,
  YouTube receives the things any YouTube player receives, such as your IP address, device and
  browser details and how you use the player, and it may show ads. This is governed by Google's
  Privacy Policy (https://policies.google.com/privacy), and by playing songs you agree to YouTube's
  Terms of Service (https://www.youtube.com/t/terms). The app uses YouTube API Services. Nothing
  reaches YouTube unless you tap Play, and your messages and summaries never do. You can manage
  data Google holds about you at https://myaccount.google.com/permissions.
  If YouTube's player refuses to play a video inside the app, the app tells our server that
  video's id and the player's error code, so the video isn't offered again. This isn't linked to
  you or your messages, and the server keeps only the video id, in memory.

- **Stability AI** (Stable Audio) makes the instrumental songs for "Hear this message as music".
  It receives only the fixed-word music description above, never your messages, names, summary or
  taste answers as you gave them, and nothing at all unless you ask for a song. See
  https://stability.ai/privacy-policy.
- **Google (Gemini API, Lyria)** sings the songs with words. It receives the finished lyrics (an AI
  retelling of the summary; with "Use words from the message" on, possibly a short phrase from the
  messages without names or numbers) and the fixed-word music description, nothing else, and only for songs with words. We use
  Google's paid API tier, under which Google does not use the requests to improve its products. See
  https://ai.google.dev/gemini-api/terms and https://policies.google.com/privacy.
- **Anthropic** also writes the lyrics for songs with words, from the summary (and, only if you
  turned the option on, the kept phrases).

**YouTube account access (Connect YouTube).** The app uses YouTube API Services with the read-only
scope `youtube.readonly`, through Android's own Google authorization screen. Honey Translate's use
and transfer of information received from Google APIs adheres to the
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy),
including the Limited Use requirements: the data is used only to pick songs for you inside the app,
is not used for advertising, is not sold, is not read by people, and is not used to train AI models.
You can remove the app's access at any time with **Disconnect** in Settings or at
https://myaccount.google.com/permissions.

- **Google Play** handles payments when you buy a song download ("Keep this song"). We receive
  the order details Google Play gives every developer (an order number, the product, the price,
  your country), not your card details. Our app checks the purchase on your phone and sends nothing
  about it to our server. The bought song is saved to your phone's Music folder; it's yours to keep
  and share, and deleting the app or the summary doesn't remove it. A song made with "Use words
  from the message" includes words the sender wrote and is for your personal use; the app and the
  file name say so.

We don't sell or share your data with anyone else, or use it for advertising.

## Legal bases (GDPR Article 6 and 9)

- **Making summaries, songs and song picks** you ask for: performance of our service to you
  (Art. 6(1)(b)). Optional features (automatic summaries, Connect YouTube, What you play,
  check-ins, songs with words, "Use words from the message") run only after you turn them on.
- **Pulse (heart rate) from Health Connect**: your explicit consent (Art. 9(2)(a)), given when you
  turn Pulse on and allow access. You can withdraw it at any time by turning Pulse off; this deletes
  every reading. The readings never leave your phone.
- **Install token, fair-use limits, request logs and summary reports**: our legitimate interest in
  keeping the service secure, available and free of abuse, and in fixing bad summaries (Art. 6(1)(f)).
- **Purchases and the records the law requires us to keep**: performance of the contract and our
  legal obligations (Art. 6(1)(b) and (c)).

## People who write to you

The messages you share were written by someone else (the sender). We process the sender's words and
display name only for the moment it takes to write your summary, and we don't keep them, build a
profile of the sender or contact them. The legal basis is our and your legitimate interest in
understanding messages addressed to you (Art. 6(1)(f)). Please share only messages you are allowed to
share. A sender who wants to exercise their rights can write to us; because we keep nothing about
them, there is normally nothing to access or delete.

## International transfers

Some of the providers above are outside the European Economic Area or process data there:
Anthropic (United States), Google (United States and other countries), and Stability AI (United
Kingdom and United States). Transfers to the United States rely on the EU-US Data Privacy Framework
where the provider is certified, and otherwise on the European Commission's Standard Contractual
Clauses. Transfers to the United Kingdom rely on the European Commission's adequacy decision. You can
ask us for a copy of the relevant safeguards.

## This website

honeytranslate.com is hosted on GitHub Pages (GitHub, Inc., United States). Like any web host,
GitHub records technical data such as your IP address when you load a page, for security; see
GitHub's privacy statement (https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement).
The website sets no cookies and uses no tracking or advertising tools. If we measure visits, we use a
cookieless, privacy-friendly counter (Plausible or Umami) that doesn't identify you, keeps no IP
addresses and is based on our legitimate interest in knowing how the site is used. If you leave your
email on the waitlist, we use it only to write to you once when the app is available, then delete it;
the form is processed by our form provider on our behalf. Remembering that you paused the site's
animations is stored only in your own browser.

## Your rights

Under the GDPR you have the right to:

- access the personal data we hold about you and get a copy of it;
- have it corrected or completed;
- have it deleted;
- restrict how we use it;
- receive it in a portable format, where processing is based on consent or contract;
- object to processing based on our legitimate interest;
- withdraw consent at any time, without affecting what was done before.

Write to murgu.lucian.a@gmail.com. We reply within one month. Because we don't store messages or
link data to you, there is usually nothing on our server to access or delete; we'll tell you if so.
You can also complain to the Romanian data protection authority, ANSPDCP
(Autoritatea Națională de Supraveghere a Prelucrării Datelor cu Caracter Personal,
https://www.dataprotection.ro), or to the authority where you live or work.

We don't make decisions about you that have legal or similarly significant effects based solely
on automated processing. The AI summaries are information for you only.

## Your choices

- Don't tap Play if you'd rather not use YouTube's player; the Spotify and YouTube buttons open
  those apps instead.
- Don't share messages you don't want summarized. Turn off automatic summaries any time in
  Settings, or remove notification access in Android settings.
- Turn off or forget your music taste in Settings (Your music), including check-in averages. Turn
  off the check-in question there, or tap "Don't ask" under a summary.
- Turn **Connect YouTube** and **What you play** on or off separately in Settings (Learn from your
  listening). Disconnecting YouTube or turning "What you play" off deletes what each learned.
- Turn Pulse off in Settings, or remove access in Health Connect. Either way the app stops reading,
  and turning it off in the app also deletes every stored reading.
- Don't tap Create if you'd rather not have a song made; nothing is sent to the music service
  otherwise. Deleting a summary deletes its song.
- Delete all saved summaries in Settings, or uninstall the app to remove everything on your phone.
- Because we don't store messages or link data to you, there's normally nothing for us to delete
  on the server. If you have a request, email murgu.lucian.a@gmail.com.

## Security

All traffic between the app and our server uses HTTPS. Message text is never written to disk or logs.
Summaries, check-ins and pulse readings are kept in the app's private storage, which Android encrypts
on the device and which other apps can't read. App backups are turned off, so none of it is copied to
cloud backups.

## Children

Honey Translate is meant for adults (18+) and is not directed at children.

## Changes

If this policy changes, we'll update it here and change the date at the top.
