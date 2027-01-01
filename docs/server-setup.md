# Server setup (teammate, about 15 minutes, before 10:30)

Needs a Google Cloud project with billing on. If billing does not work by 10:30, use any VPS with Ubuntu, 2 CPUs and 4 GB or more: everything after step 2 is the same.

1. On the Mac: `brew install --cask google-cloud-sdk`, then `gcloud init`.
2. Create the server:

```bash
gcloud services enable compute.googleapis.com
gcloud compute addresses create golden-hour --region asia-southeast1
gcloud compute instances create golden-hour --zone asia-southeast1-b \
  --machine-type e2-standard-2 --boot-disk-size 30GB \
  --image-family ubuntu-2404-lts-amd64 --image-project ubuntu-os-cloud \
  --address golden-hour --tags golden-hour
gcloud compute firewall-rules create golden-hour-web --allow tcp:80,tcp:443 --target-tags golden-hour
gcloud compute config-ssh
```

3. Install Docker on it:

```bash
gcloud compute ssh golden-hour --zone asia-southeast1-b --command \
  'curl -fsSL https://get.docker.com | sudo sh && sudo usermod -aG docker $USER'
```

4. Address: take the IP, change dots to dashes, add `.sslip.io`. Example: `34-1-2-3.sslip.io`. This is the domain for Caddy.
5. Make a Gemini API key in Google AI Studio **with billing on**, so a run does not hit the free limit. Put it only in `.env`.

Only ports 80 and 443 are open. Postgres and the Test Runner stay private. To see the Test Runner that runs on the server, add `-L 12028:localhost:12027` to an ssh command and open `localhost:12028`.

**Delete the server after the event**, or it keeps costing money.
