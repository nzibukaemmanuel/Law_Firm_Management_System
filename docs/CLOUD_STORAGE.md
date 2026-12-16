# Document storage in the cloud

Client files in a law firm are sensitive, so this page covers where to put them, how to move the files that already exist, and how to be sure nothing is lost. Everything here is about an S3-compatible bucket; the rest of the system does not change.

## 1. Choose where the files live

| Option | Good for | Watch out for |
|---|---|---|
| **AWS S3, Cape Town (`af-south-1`)** | The closest AWS region to Rwanda, mature, encryption at rest, versioning | Pay-per-use; keep the bucket private |
| **Another S3-compatible provider** (Cloudflare R2, Wasabi, DigitalOcean Spaces) | Often cheaper | The data location varies: check it against any client or bar-association rule |
| **Self-hosted MinIO on a second server** | Data stays on the firm's own hardware | The firm runs and backs it up |

Decide first whether any client or regulatory rule says where files must physically be kept. If it does, that decides the provider.

## 2. Create the bucket

- **Private**: block all public access. LEXORA never makes public links; every download goes through the API's access checks.
- **Versioning on**, so an overwritten or deleted file can be recovered.
- **Default encryption on** (the application also asks for AES-256 on every write).
- One bucket for LEXORA only.

Give LEXORA a key that can do only this (AWS example; replace `BUCKET`):

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": ["s3:ListBucket", "s3:GetBucketLocation"], "Resource": "arn:aws:s3:::BUCKET" },
    { "Effect": "Allow", "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"], "Resource": "arn:aws:s3:::BUCKET/*" }
  ]
}
```

Nothing else: no bucket creation, no policy changes, no other buckets. Put the key in `.env.prod` (`S3_ACCESS_KEY`, `S3_SECRET_KEY`), never in git.

## 3. Move the existing files (one time)

Switching does not copy anything by itself. Use the built-in copy, which checks every file and never deletes:

1. Back up first (`scripts/backup.sh`) and set in `.env.prod`: `STORAGE_TYPE=s3`, `S3_BUCKET`, `S3_REGION`, `S3_ENDPOINT` and `S3_PATH_STYLE` (non-AWS), and the key.
2. Run the copy once. It starts the API, copies, and exits:
   ```
   docker compose -f docker-compose.prod.yml --env-file .env.prod run --rm -e STORAGE_MIGRATE=true backend
   ```
3. Read the last lines of the output:
   - `Everything is in the bucket and verified` (exit code 0): every file was copied, read back from the bucket and compared by size and SHA-256, and every file the database refers to exists.
   - `MISMATCH`, `UNREADABLE` or `MISSING everywhere` (exit code 1): fix the cause (permissions, space, a file already missing on the old disk) and run it again. It only copies what is not there yet, so repeating is safe.
4. Start the system normally (without `STORAGE_MIGRATE`). **Keep the old `documents` volume** until you have worked with the new store for a few weeks.

The status page then shows "Document storage": it writes, reads back and deletes a small test file in the bucket every minute at most, and turns red with the reason if the key, policy or bucket is wrong.

## 4. Back up the bucket too

`scripts/backup.sh` protects the database, not the bucket. The bucket needs its own protection:

- Versioning on (above), and a **lifecycle rule** that keeps old versions for at least 30 days.
- A copy in a **second bucket in another region or account** (replication on AWS; `rclone sync` or MinIO mirroring elsewhere), so a deleted bucket or a stolen key cannot destroy both.
- Different credentials for the copy than LEXORA uses, and no delete permission on the copy for LEXORA's key.

## 5. Test a restore (do this once, before relying on it)

1. In the portal or the Documents screen upload a test file and note its name.
2. Find its object in the bucket (the key is a UUID) and delete the object in the provider's console.
3. Confirm downloading it in LEXORA now fails.
4. Restore the previous version in the console (or copy it back from the second bucket).
5. Confirm the download works again.

If any step surprises you, fix it now, not during an incident.
