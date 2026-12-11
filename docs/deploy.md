# Deploying the backend

The recommended host is **Google Cloud Run**: HTTPS out of the box, scales to zero
(you pay nothing while nobody uses the app), secrets in Secret Manager, logs in Cloud Logging.
The same `backend/Dockerfile` runs on Fly.io, Render, Railway or any VPS with Docker.

## One-time setup (about 15 minutes)

You need a Google Cloud project with billing turned on and the `gcloud` CLI.

```bash
PROJECT=your-project-id
REGION=europe-west1          # pick one near your users
gcloud config set project $PROJECT
gcloud services enable run.googleapis.com secretmanager.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com

# Secrets: the Anthropic key, the app key, and the token-signing secret.
printf '%s' "sk-ant-..." | gcloud secrets create anthropic-api-key --data-file=-
python -c "import secrets; print(secrets.token_urlsafe(32), end='')" | gcloud secrets create honey-app-key --data-file=-
python -c "import secrets; print(secrets.token_urlsafe(48), end='')" | gcloud secrets create honey-token-secret --data-file=-

# Let Cloud Run read them.
SA=$(gcloud projects describe $PROJECT --format='value(projectNumber)')-compute@developer.gserviceaccount.com
for s in anthropic-api-key honey-app-key honey-token-secret; do
  gcloud secrets add-iam-policy-binding $s --member=serviceAccount:$SA --role=roles/secretmanager.secretAccessor
done
```

## Deploy (and every update after)

```bash
cd backend
gcloud run deploy honey-translate \
  --source . --region $REGION --allow-unauthenticated \
  --max-instances 1 --concurrency 20 --memory 512Mi --timeout 120 \
  --set-secrets ANTHROPIC_API_KEY=anthropic-api-key:latest,HONEY_APP_KEY=honey-app-key:latest,HONEY_TOKEN_SECRET=honey-token-secret:latest \
  --set-env-vars HONEY_GLOBAL_DAILY_LIMIT=2000
```

`--allow-unauthenticated` only means Google doesn't require a Google login. The API
still requires the app key and a per-install token. `--max-instances 1` keeps the in-memory
rate limits exact. If you outgrow one instance, move the limits to Redis (Memorystore).

### Optional: play songs inside the app

The ▶ Play button needs a YouTube Data API key. Without it the app keeps working and shows only
the Spotify / YouTube buttons.

```bash
gcloud services enable youtube.googleapis.com
# Create the key in the console: APIs & Services > Credentials > Create credentials > API key.
# Restrict it to "YouTube Data API v3". Then store it and add it to the deploy:
printf '%s' "AIza..." | gcloud secrets create youtube-api-key --data-file=-
gcloud secrets add-iam-policy-binding youtube-api-key --member=serviceAccount:$SA --role=roles/secretmanager.secretAccessor
# and append to --set-secrets above: ,HONEY_YOUTUBE_API_KEY=youtube-api-key:latest
```

Free quota is 10,000 units a day and one lookup costs 100, so the server stops at 90 lookups a
day (`HONEY_YOUTUBE_DAILY_SEARCHES`) and caches results. Before a public launch, request more
through YouTube's free API Compliance Audit form.

### Optional: songs made from a message

"Hear this message as music" needs a Stability AI key (Stable Audio 2.5, $0.08 per song, failed
songs aren't charged). Without it the app hides the button. Steps are in
[docs/song-generation.md](song-generation.md). For Cloud Run:

```bash
printf '%s' "sk-..." | gcloud secrets create stability-api-key --data-file=-
gcloud secrets add-iam-policy-binding stability-api-key --member=serviceAccount:$SA --role=roles/secretmanager.secretAccessor
# and append to --set-secrets above: ,HONEY_STABILITY_API_KEY=stability-api-key:latest
# caps (defaults shown): --set-env-vars HONEY_SONGS_GLOBAL_DAILY=30,HONEY_SONGS_PER_DAY=3
```

The command prints the service URL, for example `https://honey-translate-xxxx.europe-west1.run.app`.

## Point the app at it

1. Put the URL and app key in the release build, so users never type them. In
   `android/gradle.properties` (or better, `~/.gradle/gradle.properties`, which isn't committed):
   ```
   honey.serverUrl=https://honey-translate-xxxx.europe-west1.run.app
   honey.appKey=<the value of the honey-app-key secret>
   ```
2. Build a release (`./gradlew :app:bundleRelease`) and upload the `.aab` to Play Console.

The app key in the APK only stops casual misuse, because it can be extracted. The real protection
is the per-install token, the per-install and global rate limits, and the ability to block
an install with `HONEY_BLOCKED_INSTALLS`. The next hardening step is Google Play Integrity,
which lets the server accept only genuine installs from Play.

## Keep an eye on

- **Cost:** set a budget alert in Cloud Billing, and a monthly spend limit in the Claude Console.
  `HONEY_GLOBAL_DAILY_LIMIT` caps summaries per day across all users.
- **Reports:** in Cloud Logging, search `summary_report` to read "Report this summary" submissions.
- **Abuse:** a 429 spike in the logs means someone is hammering the API. Block the install, or
  rotate `honey-app-key` and ship an app update.
