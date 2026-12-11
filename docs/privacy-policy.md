# Honey Translate privacy policy

_Last updated: [DATE]_

Honey Translate ("the app") is made by [DEVELOPER NAME] ("we"). This policy explains what
happens to your data when you use the app. Contact: [CONTACT EMAIL].

## The short version

- Messages you share with the app are sent to our server and to Anthropic's Claude AI to be
  summarized. **We don't store your messages.**
- Summaries stay **on your phone** for 7 days, then they're deleted. You can delete them sooner.
- Your music taste (for song picks) stays **on your phone**. A small part of it travels with
  each summary request so the songs fit you, and our server doesn't keep it.
- We don't have accounts, we don't sell data, and we don't show ads. (YouTube's player, if you
  tap Play on a song, may show YouTube's own ads.)
- Summaries are AI-generated, may be wrong, and are never advice.

## What we process and why

| Data | When | Why | Kept |
|---|---|---|---|
| Message text and the sender's display name | When you share or paste messages, or when automatic summaries are on and a long message burst arrives in a chat app you picked | To create the summary | Not stored. It's processed in memory and discarded once the summary is returned. |
| AI summaries | After each summary | So you can reread recent summaries | On your phone only, deleted after 7 days or when you delete them in Settings. |
| Your music taste: the answers you give (what music should do after a hard message, a music era, up to 5 artists) and what the app learns from your thumbs up/down and from which songs you open | Answers: only if you fill them in (you can skip). Learning: when you rate or open a song | To pick songs that fit you | On your phone only, until you tap "Forget my taste" in Settings or uninstall. With each summary request the app sends a short version: the answers, up to 5 liked and 10 avoided artist names, and a few numbers per music mood. The server uses it in memory to choose songs and doesn't store or log it. Turn "Songs that fit you" off in Settings and nothing about your taste is sent. |
| An anonymous install token | The first time the app contacts the server | To apply fair-use limits and block abuse. It's a random ID, not linked to you, your phone number or your Google account. | On your phone, and checked by the server on each request. The server doesn't keep a list of tokens. |
| Summary reports | Only if you tap "Report this summary" | To find and fix bad or harmful summaries | The summary you saw, its intensity and emotion, and your optional note. No messages and no install token. Kept up to 12 months. |
| Technical request data (IP address, time, status code) | On each request | Security and keeping the service running | In our hosting provider's logs, up to 30 days. Message content is never logged. |

**Automatic summaries** are off by default. They only work after you turn them on and grant
Android's notification access. The app then reads notifications from the chat apps you tick,
skips group chats, and only sends long message bursts for summarizing. Short messages are
dropped from memory without being sent.

## Who else processes data

- **Anthropic** (Claude API) produces the summaries. It receives the message text and sender
  name (and, if you set them, your music era, artist names and what music should do afterwards, to
  suggest songs), and processes them under its commercial API terms. Anthropic does not use API data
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

We don't sell or share your data with anyone else, or use it for advertising.

## Your choices

- Don't tap Play if you'd rather not use YouTube's player; the Spotify and YouTube buttons open
  those apps instead.
- Don't share messages you don't want summarized. Turn off automatic summaries any time in
  Settings, or remove notification access in Android settings.
- Turn off or forget your music taste in Settings (Your music).
- Delete all saved summaries in Settings, or uninstall the app to remove everything on your phone.
- Because we don't store messages or link data to you, there's normally nothing for us to delete
  on the server. If you have a request, email [CONTACT EMAIL].

## Security

All traffic between the app and our server uses HTTPS. Message text is never written to disk or logs.

## Children

Honey Translate is meant for adults (18+) and is not directed at children.

## Changes

If this policy changes, we'll update it here and change the date at the top.
