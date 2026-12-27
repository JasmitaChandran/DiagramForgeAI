# Deploy DiagramForge AI without a paid service

The two independent delivery paths are a private full-stack host and a
public [GitHub Pages portfolio](#publish-the-static-portfolio). Use the
portfolio or local Compose if free compute is unavailable. No script
creates OCI resources, changes billing, registers a domain, uploads
credentials or connects to a remote machine.

## Stop conditions and eligibility

Provider documentation checked **2026-12-19**. Recheck before each launch.
The console for the actual tenancy is authoritative for availability,
eligibility and remaining allowances. No OCI session or target address
was available for this rehearsal. No cloud resource or site was published.

1. Review the [Oracle Free Tier FAQ](https://www.oracle.com/cloud/free/faq/).
   Use a Free Tier tenancy only. New accounts may require identity and card
   verification with a temporary authorization hold. If this is unacceptable,
   use the static or local path. Skip optional paid support. Never upgrade,
   enable Pay As You Go or count trial balances as budget. Choose an eligible
   home region before confirming signup and enroll in MFA.
2. Inspect **Governance & Administration → Limits, Quotas and Usage** and
   **Billing & Cost Management → Cost Analysis**. Check existing compute,
   retained boot volumes, storage, networking and backups across compartments.
   [Oracle's Always Free documentation](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm)
   currently lists 1,500 A1 OCPU-hours and 9,000 GB-hours per month across
   the tenancy. One **VM.Standard.A1.Flex at 2 OCPUs and 12 GB** for 31 days
   consumes 1,488 OCPU-hours and 8,928 GB-hours. Reserve the entire allocation
   for this one instance. Earlier, larger quotas are unsafe assumptions.
3. Stay within the home-region combined **200 GB** boot and block storage
   allowance and **five** total volume backups. Plan one 80 GB eligible boot
   volume, no attached disks, no paid performance upgrades, replicas or
   automatic cloud backups. Do not proceed unless the console confirms the
   selected storage is free. The [network pricing page](https://www.oracle.com/cloud/networking/virtual-cloud-network/pricing/)
   lists 10 TB/month free internet egress. Check remaining tenancy allowance
   and keep the demo small. Do not enable cross-region transfers.
4. Reject any nonzero cost, trial-only entitlement or unclear charge,
   including for the OS, IP, gateway or volume. Recheck after launch and
   whenever usage changes. Do not rely on alerts to cap spend. A missing
   shape or “out of host capacity” is a blocker. Wait or try an eligible
   availability domain in the same home region. Never switch to a paid shape.
   Oracle may reclaim idle hosts. Retain verified offline backups and accept
   reclamation. Never create synthetic load to evade the idle policy.

## Five profiles

| Purpose | Entry point | Exposure |
| --- | --- | --- |
| Local development | `./scripts/init-env.py`, then `docker compose -f docker-compose.yml up --build -d --wait --wait-timeout 240` | Loopback web 5173 and gateway 8080. Optional local [models](docs/generation.md). |
| Lightweight cloud | `./deploy.sh TAG` after installing the release | Nginx at 127.0.0.1:5173. No model or monitoring containers by default. |
| Full observability | Enable `DF_OBSERVABILITY=true` in `.env.cloud`, redeploy the same tag and run the sampler | Adds only loopback Prometheus and Grafana. Independent of model selection. |
| Automated tests | [TESTING.md](TESTING.md) and `scripts/integration.py` | Dedicated randomized Compose project, isolated volumes, loopback ports and disabled inference with [test settings](docker-compose.test.yml). |
| Static portfolio | `cd frontend && npm ci --ignore-scripts && npm run build:portfolio` | A static directory, no services, registration, uploads or live AI. |

[docker-compose.yml](docker-compose.yml) links to [compose.yaml](compose.yaml)
so existing local commands continue to work. Preserve symlinks with Git.
The cloud operator combines this base with [cloud](docker-compose.cloud.yml)
and optionally [monitoring](docker-compose.observability.yml). Use the wrappers
for cloud operations. A bare `docker compose up` selects the development
project and bypasses the release and restore state.

## Provision a private ARM host manually

Only continue after passing every cost check.

1. Generate a dedicated key locally with `ssh-keygen -t ed25519 -f ~/.ssh/diagramforge`.
   Set a passphrase. Keep the private key on the workstation.
2. In the **home region**, create or reuse an eligible VCN, public subnet,
   internet gateway and default route to it. Use a dedicated security list
   or network security group. Inspect the union of applicable rules.
   Remove broad default ingress from this dedicated network. Permit stateful
   TCP **22** only from the operator's current public address with a /32
   mask. Leave all application, data and monitoring ports closed to the
   internet. Allow necessary outbound DNS, time sync, package and HTTPS
   downloads. Skip managed NAT, load balancing, managed databases, premium
   network options and paid monitoring.
3. In **Compute → Instances → Create instance**, select the eligible
   Canonical Ubuntu 24.04 LTS ARM64 platform image, A1 shape and settings
   above. Use the subnet and one ephemeral public address only when its free
   eligibility is confirmed. Supply the contents of `~/.ssh/diagramforge.pub`.
   Review the estimate and all limits again before creating the VM.
4. Verify the host key fingerprint through a trusted management channel.
   Set `VM` on the workstation to the assigned address. Test key login in a
   second terminal before disabling password login. Keep that session open.

```sh
ssh -i ~/.ssh/diagramforge -o IdentitiesOnly=yes ubuntu@"$VM"
# On the VM
uname -m
nproc
free -h
df -h /
printf '%s\n' 'PasswordAuthentication no' 'KbdInteractiveAuthentication no' \
  'PermitRootLogin no' 'AllowTcpForwarding local' \
  'PermitOpen 127.0.0.1:5173 127.0.0.1:3000 127.0.0.1:9090' \
  | sudo tee /etc/ssh/sshd_config.d/00-diagramforge.conf >/dev/null
sudo sshd -t && sudo systemctl reload ssh
```

Verify `aarch64`, two online CPUs numbered 0 and 1 and the intended memory
and disk. Restrict the host firewall as well as OCI ingress. Preserve the
image's required platform and metadata rules. Docker port forwarding can
bypass host firewall policy. Cloud Compose always binds to loopback.

## Install Docker and a release

Use a clean Ubuntu host. Follow [Docker Engine for Ubuntu](https://docs.docker.com/engine/install/ubuntu/)
for supported ARM64 packages, conflicting packages and updates. Use root
via `sudo` for Docker operations. Docker group membership is privileged.
The following assumes Ubuntu Noble and a dedicated fresh engine.

```sh
sudo apt-get update
sudo apt-get install -y ca-certificates curl git python3 openssl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
sudo tee /etc/apt/sources.list.d/docker.sources >/dev/null <<'APT'
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: noble
Components: stable
Architectures: arm64
Signed-By: /etc/apt/keyrings/docker.asc
APT
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo docker version
sudo docker compose version
```

Use a Compose plugin supporting `!override` and `!reset` (2.24.4 or later).
Use [operations](OPERATIONS.md) to bound disk before importing images.
Choose a reviewed public repository and published release. The following
example uses the local rehearsal version. Set `REPO` to the actual
`OWNER/REPOSITORY` and `TAG` to its existing version tag. No public
repository is assumed.

```sh
TAG=v0.1.0
: "${REPO:?Set REPO to your public owner/repository}"
git clone --branch "$TAG" --depth 1 "https://github.com/$REPO.git" diagramforge
cd diagramforge
export BUNDLE="diagramforge-$TAG-linux-arm64.tar.gz"
for file in "$BUNDLE" "$BUNDLE.sha256"
do
  curl -fL "https://github.com/$REPO/releases/download/$TAG/$file" -o "$file" || exit 1
done
sha256sum -c "$BUNDLE.sha256" && sudo docker load -i "$BUNDLE"
sudo ./scripts/init-env.py
sudo cp -n .env.cloud.example .env.cloud
sudo ./scripts/validate-profiles.py
sudo ./deploy.sh "$TAG"
sudo ./healthcheck.sh
```

Verify the source tag and release publisher independently before running
privileged commands. A checksum from the same source detects transfer errors.
### Install the local v0.1.0 bundles without GitHub

For a first install on an eligible ARM64 host with Docker configured above,
run this from the workstation's project directory. Set `VM` as above.
The archives in `dist/v0.1.0` are local release outputs. Send only the
source and image bundles and their checksums.

```sh
cd dist/v0.1.0
scp -i ~/.ssh/diagramforge -o IdentitiesOnly=yes \
  diagramforge-v0.1.0-source.tar.gz diagramforge-v0.1.0-source.tar.gz.sha256 \
  diagramforge-v0.1.0-linux-arm64.tar.gz diagramforge-v0.1.0-linux-arm64.tar.gz.sha256 \
  ubuntu@"$VM":
ssh -i ~/.ssh/diagramforge -o IdentitiesOnly=yes ubuntu@"$VM"
```

On the VM, check both files and install into a fresh directory. Stop if
there is an existing installation. Use [the upgrade procedure](OPERATIONS.md)
to preserve its data and secrets.

```sh
set -e
cd "$HOME"
test ! -e diagramforge
sha256sum -c diagramforge-v0.1.0-source.tar.gz.sha256
sha256sum -c diagramforge-v0.1.0-linux-arm64.tar.gz.sha256
tar -xzf diagramforge-v0.1.0-source.tar.gz
sudo docker load -i diagramforge-v0.1.0-linux-arm64.tar.gz
cd diagramforge
sudo ./scripts/init-env.py
sudo cp -n .env.cloud.example .env.cloud
sudo ./scripts/validate-profiles.py
sudo ./deploy.sh v0.1.0
sudo ./healthcheck.sh
```

For future image releases, build on an ARM64 workstation with
`./scripts/init-env.py` then `./scripts/release.sh v0.1.0`. Files are under
`target/releases/`. Never transfer a developer's secrets, local database or
model directory with the source. Alternatively use
`sudo ./deploy.sh v0.1.0 --build` on an idle fresh VM with sufficient build
space. Keep the same checkout path, project, keys, `.env` and `.cloud/`
directory across upgrades.

## Secure access

**Default** — Leave port 5173 closed externally. Run this on the workstation
and keep it open for the session. Only forward to loopback. Never use
`ssh -g`, a wildcard bind or a public HTTP proxy.

```sh
ssh -NT -i ~/.ssh/diagramforge -o IdentitiesOnly=yes -o ExitOnForwardFailure=yes \
  -L 127.0.0.1:5173:127.0.0.1:5173 ubuntu@"$VM"
```

Open [the forwarded application](http://127.0.0.1:5173). The HTTP endpoints
are confined to each end of the encrypted SSH tunnel. Do not use a public
IP URL. Close the session after the demo. Use Pages for anonymous visitors.

**Optional HTTPS** — Only if you already control a compatible free DNS
hostname, can renew it at zero cost and have a trusted audience. Point its A
record at the VM. Remove stale AAAA records. Use host Nginx with a free
Let's Encrypt certificate. A GitHub Pages hostname cannot be reassigned to
the VM. Without DNS control, keep SSH as the sole public entry.

1. Keep port 80 blocked while installing host Nginx and
   [Certbot](https://certbot.eff.org/instructions?os=snap&ws=nginx).
   Use a clean host. Disable Ubuntu's default site. The supplied HTTP
   listener serves only validation files. The app remains on loopback.
2. Replace the example domain and client /32 below with your own values.
   Enable public TCP 80 only for ACME validation and renewals. Restrict
   443 in both OCI and the host firewall to the authorized client range.
   Do not open 5173, 8080, 3000 or 9090.

```sh
sudo apt-get install -y nginx snapd
sudo snap install --classic certbot
sudo install -d /var/www/diagramforge-acme
sudo unlink /etc/nginx/sites-enabled/default
sudo install -m 0644 infrastructure/cloud/acme.conf /etc/nginx/conf.d/acme.conf
sudo nginx -t && sudo systemctl reload nginx
# Now permit TCP 80 for ACME and set HOST and CLIENT before continuing.
: "${HOST:?Set your free hostname}" "${CLIENT:?Set one trusted IPv4 address}"
sudo /snap/bin/certbot certonly --webroot -w /var/www/diagramforge-acme -d "$HOST"
sed -e "s/demo.example.invalid/$HOST/g" -e "s/192.0.2.42/$CLIENT/g" infrastructure/cloud/https.conf \
  | sudo tee /etc/nginx/conf.d/diagramforge.conf >/dev/null
sudo nginx -t && sudo systemctl reload nginx
sudo install -d /etc/letsencrypt/renewal-hooks/deploy
printf '%s\n' '#!/bin/sh' 'nginx -t && systemctl reload nginx' \
  | sudo tee /etc/letsencrypt/renewal-hooks/deploy/diagramforge >/dev/null
sudo chmod 0755 /etc/letsencrypt/renewal-hooks/deploy/diagramforge
sudo /snap/bin/certbot renew --dry-run
sudoedit .env.cloud  # Set DF_ORIGIN to the exact https:// hostname, without a trailing slash.
sudo ./deploy.sh "$TAG"
```

From the allowed workstation, verify
`curl -fsS "https://$HOST/api/v1/gateway/status"`. Check the certificate
chain without disabling verification. Plain HTTP for that route must return
404. If any test fails, close 80/443, revert to the loopback origin and
use SSH. Review [security limitations](SECURITY.md) before external use.

## Enable one local model

Keep `DF_INFERENCE=false` for the lightest deployment. Install only the
selected chat model and MiniLM. Check free space and [model terms](COST_AND_LICENSES.md)
first. Set `DF_MODEL` to `qwen3:4b-instruct` or the smaller, separately
licensed `gemma3:1b`. No model weights ship with this repository.

```sh
sudoedit .env.cloud
sudo ./deploy.sh models
# After BOTH installed digests verify, set DF_INFERENCE=true.
sudoedit .env.cloud
sudo ./deploy.sh "$TAG"
sudo ./healthcheck.sh
```

The helper uses the private Ollama service to pull the two named local
models and checks pinned manifest hashes. Unexpected tag changes stop
activation. Both chat settings point to the selected model. Switching is
deliberate. Disable inference and redeploy before changing the selection,
then repeat the install and activation steps. Only one model can be loaded
at once. MiniLM and chat alternate. Reindex older lexical documents before
testing semantic search. See [measured limits](OPERATIONS.md).

## Publish the static portfolio

[GitHub Pages limits](https://docs.github.com/en/pages/getting-started-with-github-pages/github-pages-limits)
allow public GitHub Free portfolio repositories with a site size up to
1 GB and a soft bandwidth limit of 100 GB/month. Keep source and site small,
omit weights and test data outside the curated fixtures. Never use Pages to
collect credentials. Public source disclosure is an operator decision.
No remote has been configured here.

1. Review your public source tree for secrets. Publish it yourself to a
   public repository with a reviewed `main` branch. In **Settings → Pages**
   select **GitHub Actions**. Use the free `github.io` URL and
   [enforce HTTPS](https://docs.github.com/en/pages/getting-started-with-github-pages/securing-your-github-pages-site-with-https).
2. Follow [GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions).
   Use standard public Linux runners only. No larger, private or billed
   runners. Ensure paid overages are disabled and at least 10 MB of the
   shared free artifact quota remains. If in doubt, skip publication.
3. Manually dispatch **Portfolio Pages** from `main`, checking the free
   storage confirmation only after verification. The [workflow](.github/workflows/pages.yml)
   tests a repository subpath, bounds the upload to under 5 MiB, requests
   one-day retention and publishes only `frontend/portfolio-dist`. Verify
   the resulting HTTPS link and GitHub link. The workflow derives the latter
   from the actual repository. No VM is required.
4. The demo contains a browser editor, JSON download, recorded RAG results,
   change proposals, a recorded replica outage and two saved graph versions.
   A restrictive connection policy blocks API calls. The editor keeps drafts
   in memory. Recorded examples remain fixed when the canvas changes.

Local rehearsal without a remote or artifact storage uses the following.
Set `VITE_GITHUB_URL` to the actual public repository HTTPS URL if available.
The local build omits that button when the URL is unset.

```sh
cd frontend
npm ci --ignore-scripts
npm run build:portfolio
npx playwright install chromium
npm run test:portfolio
npm run preview -- --outDir portfolio-dist --base /showcase/ --host 127.0.0.1 --port 4182
```

## Build a release

[Verify](.github/workflows/ci.yml) runs Maven, PostgreSQL Testcontainers,
npm and OSV checks, both frontend builds, deterministic tests, Docker builds,
integration and browser journeys. For a release, manually run **Verify**
on an existing reviewed `vMAJOR.MINOR.PATCH` tag and select the draft option.
After verification, it checks image platforms and packages separate native
Linux ARM64 and amd64 archives on [standard runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners).
Only five application images are included. Review both SHA-256 files and
the platform list before publishing the draft. [GitHub Releases](https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases)
limits each asset to under 2 GiB. No paid registry, SSH credential, cloud
runner, hosted model or automatic VM deployment is configured.
