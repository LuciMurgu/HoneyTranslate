#!/usr/bin/env bash
# One-time setup so GitHub Actions can upload Honey Translate to Google Play.
# Run it in Google Cloud Shell (shell.cloud.google.com), signed in with the same Google
# account as Play Console:
#
#   bash <(curl -fsSL https://raw.githubusercontent.com/LuciMurgu/HoneyTranslate/claude/project-thread-kw14gj/tools/play/setup-cloud.sh)
#
# What it creates (all free, no billing account needed):
#   - a Google Cloud project "honeytranslate-play-NNNNNN"
#   - a service account "play-uploader" with NO keys: GitHub signs in to it with
#     Workload Identity Federation, and only workflows of LuciMurgu/HoneyTranslate
#     (repository id 1492616584) are accepted.
# At the end it prints two lines to paste back to Claude, and the e-mail address to
# invite in Play Console. Running it again reuses what already exists.
set -euo pipefail

REPO_ID=1492616584
POOL=github
PROVIDER=honeytranslate
SA_NAME=play-uploader

PROJECT="${1:-}"
if [ -z "$PROJECT" ]; then
  PROJECT=$(gcloud projects list --filter="projectId:honeytranslate-play-*" --format="value(projectId)" --limit=1 || true)
fi
if [ -z "$PROJECT" ]; then
  PROJECT="honeytranslate-play-$(( RANDOM % 900000 + 100000 ))"
  echo "Creating project $PROJECT ..."
  gcloud projects create "$PROJECT" --name="Honey Translate Play"
fi
gcloud config set project "$PROJECT" >/dev/null
NUMBER=$(gcloud projects describe "$PROJECT" --format="value(projectNumber)")

echo "Turning on the APIs (takes a minute) ..."
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com \
  iamcredentials.googleapis.com sts.googleapis.com

SA="$SA_NAME@$PROJECT.iam.gserviceaccount.com"
gcloud iam service-accounts describe "$SA" >/dev/null 2>&1 || \
  gcloud iam service-accounts create "$SA_NAME" --display-name="Honey Translate Play uploader"

gcloud iam workload-identity-pools describe "$POOL" --location=global >/dev/null 2>&1 || \
  gcloud iam workload-identity-pools create "$POOL" --location=global --display-name="GitHub Actions"

gcloud iam workload-identity-pools providers describe "$PROVIDER" --location=global \
    --workload-identity-pool="$POOL" >/dev/null 2>&1 || \
  gcloud iam workload-identity-pools providers create-oidc "$PROVIDER" --location=global \
    --workload-identity-pool="$POOL" --display-name="HoneyTranslate repo" \
    --issuer-uri="https://token.actions.githubusercontent.com" \
    --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id,attribute.repository=assertion.repository" \
    --attribute-condition="assertion.repository_id=='$REPO_ID'"

MEMBER="principalSet://iam.googleapis.com/projects/$NUMBER/locations/global/workloadIdentityPools/$POOL/attribute.repository_id/$REPO_ID"
for ROLE in roles/iam.workloadIdentityUser roles/iam.serviceAccountTokenCreator; do
  gcloud iam service-accounts add-iam-policy-binding "$SA" --role="$ROLE" --member="$MEMBER" >/dev/null
done

cat <<DONE

==================== Done ====================
1) Paste these two lines to Claude (they are not secret):

PLAY_WIF_PROVIDER=projects/$NUMBER/locations/global/workloadIdentityPools/$POOL/providers/$PROVIDER
PLAY_SERVICE_ACCOUNT=$SA

2) In Play Console > Users and permissions > Invite new users, invite:
   $SA
==============================================
DONE
