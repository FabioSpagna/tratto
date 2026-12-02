# Privacy policy – Tratto

*Last updated: 2 December 2026*

The official policy for all Spagnasoft apps, Tratto included, is published at
<https://www.spagnasoft.net/?page_id=745> (Italian and English). This file summarizes it for the source repository.

Tratto is an open-source notes app developed by Fabio Spagnuolo. It is built to work offline: your notes stay on
your device unless you decide otherwise.

## Beta, free, no server
Tratto is a **free beta**: it costs nothing, has no in-app purchases and no subscriptions. It has **no server
component**: the developer runs no server that receives, stores or processes your data.

## What Tratto does not do
- No account, no sign-up, no servers of ours.
- No advertising, no analytics, no tracking.
- Your notes, handwriting, converted text and settings are never sent to the developer.

## Data stored on your device
Notebooks, pages, strokes, converted text, personal dictionary words and settings are stored in the app's private
storage on your device. Android's cloud backup is disabled for this data; device-to-device transfer (when you move
to a new device) is allowed.

## When Tratto uses the network
Only in these cases, and only after you ask for them:
- **Handwriting recognition models** (Google ML Kit, about 20 MB per language) are downloaded from Google when you
  confirm. Recognition itself runs on the device. Google ML Kit may send Google technical diagnostics and usage
  metrics (such as device model, app version and API performance), which do not include your notes or handwriting.
  See [Google's ML Kit terms](https://developers.google.com/ml-kit/terms) and
  [Google's privacy policy](https://policies.google.com/privacy).
- **Optional local AI model** (Gemma 4 E2B by Google, Apache 2.0, about 2.8 GB) is downloaded from Hugging Face
  (the GGUF conversion published by ggml-org, pinned to one exact file and checked by SHA-256) when you ask for it.
  The model runs in an isolated process on the device with no internet access.
- **Backup and sync** write your notebooks to a file or folder that **you** choose (for example in Google Drive,
  Dropbox, OneDrive, Synology Drive or your own NAS). That data is then handled by the service you chose, under
  its own privacy policy. Tratto stores the address and credentials of a NAS you configure only on the device.

## Permissions
- Internet: only for the downloads and sync described above.
- Files you pick through the system picker (backup, export, sync): only the file or folder you choose.

## Children
Tratto is not directed at children and collects no personal data from anyone.

## Deleting your data
Uninstalling the app deletes all data stored on the device. Backups and sync files you created stay where you put
them and you can delete them there.

## Contact
Questions or requests: open an issue at <https://github.com/FabioSpagna/tratto/issues>.

## Changes
Changes to this policy are published in this file; its history is visible in the repository.
