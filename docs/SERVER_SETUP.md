# Shared server setup (all three portfolio projects)

One free Oracle Cloud ARM server runs the backends of all three projects (#46). This guide sets up the
shared parts once (server, firewall, Docker, Caddy) and then deploys Trading Dashboard. The other two
projects only repeat the "Add a project" steps at the end.

Free-tier facts were checked in December 2026; check them again if something looks different.

```
Browser ── https://<project>.vercel.app ──────────▶ Vercel (Angular files only)
   │
   └── https://<name>.duckdns.org (/api, /ws) ──▶ Oracle server ── Caddy (ports 80/443, free HTTPS)
                                                            └─ edge network ─▶ trading-gateway ─▶ Kafka, Redis, Postgres, engine
```

## What you need (all free)

| Account | Why | Notes |
|---|---|---|
| [Oracle Cloud Free Tier](https://www.oracle.com/cloud/free/) | The server | Asks for a phone number and a card to check who you are; the card isn't charged unless you upgrade ([Oracle docs](https://docs.oracle.com/iaas/Content/FreeTier/freetier.htm)). The **home region** can't be changed later: pick one near you (e.g. India West – Mumbai) |
| [DuckDNS](https://www.duckdns.org) (sign in with GitHub) | A free name for the server, e.g. `arfath-trading.duckdns.org` | One name per project (up to 5 per account). Keep the token on that page private |
| [Vercel](https://vercel.com) Hobby (sign in with GitHub) | Hosts the Angular apps | Personal, non-commercial use |
| GitHub | Code, CI, container images (GHCR) | Already set up |

## 1. Create the server

1. On the laptop, make an SSH key (Windows has OpenSSH built in):
   ```powershell
   ssh-keygen -t ed25519 -f $HOME\.ssh\oracle-portfolio
   ```
   Press Enter for no passphrase, or set one. The public half is `$HOME\.ssh\oracle-portfolio.pub`.
2. Oracle console → **Compute → Instances → Create instance**:
   - **Image:** Canonical Ubuntu, the newest LTS offered (26.04 or 24.04), the normal image, not "Minimal".
   - **Shape:** Ampere, `VM.Standard.A1.Flex`. Use the largest OCPU and memory values the console marks **Always Free**.
   - **Networking:** create a new virtual cloud network with a public subnet, and keep "Assign a public IPv4 address" on.
   - **SSH keys:** upload `oracle-portfolio.pub`.
   - **Boot volume:** the default (about 47 GB) is enough. Always Free includes 200 GB of block storage in total.
   - Click **Create**. If it says **Out of capacity**, that's common for free ARM servers: try another availability domain, or retry later.
3. Note the **public IP address** on the instance page.

## 2. Open ports 80 and 443

Oracle blocks these in two places, and both must be opened.

1. **The cloud network:** Instance → Subnet → Security list → **Add ingress rules**. Source `0.0.0.0/0`:
   - TCP, destination port `80`
   - TCP, destination port `443`
   - UDP, destination port `443` (for HTTP/3; optional)
2. **The server's own firewall.** Do this before installing Docker, so the saved rules don't include Docker's:
   ```bash
   ssh -i ~/.ssh/oracle-portfolio ubuntu@<public-ip>
   sudo iptables -L INPUT --line-numbers        # find the line number of the "REJECT" rule, e.g. 6
   sudo iptables -I INPUT 6 -p tcp --dport 80  -m state --state NEW -j ACCEPT   # use that number
   sudo iptables -I INPUT 6 -p tcp --dport 443 -m state --state NEW -j ACCEPT
   sudo iptables -I INPUT 6 -p udp --dport 443 -j ACCEPT
   sudo netfilter-persistent save
   ```

## 3. Point the DuckDNS name at the server

On duckdns.org, put the server's public IP next to your name (e.g. `arfath-trading`) and click **update ip**. Oracle keeps the same public IP unless the instance is deleted, so this is a one-time step. Check it from the laptop with `nslookup arfath-trading.duckdns.org`.

## 4. Prepare the server

```bash
sudo apt update && sudo apt upgrade -y

# 4 GB of swap: a safety net if a container briefly needs more memory than planned
sudo fallocate -l 4G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

Ubuntu installs security updates automatically (`unattended-upgrades` is on by default).

## 5. Install Docker Engine

These are the steps from [Docker's Ubuntu guide](https://docs.docker.com/engine/install/ubuntu/):

```bash
sudo apt install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
sudo tee /etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

sudo usermod -aG docker ubuntu     # run docker without sudo; log out and back in afterwards
```

Check it with `docker run --rm hello-world`.

## 6. Start Caddy (shared, once)

Caddy is the only thing that listens on the internet. It gets and renews free HTTPS certificates by
itself and forwards each project's name to that project's containers.

```bash
git clone https://github.com/arfath-abbas/Trading-Dashboard.git ~/trading-dashboard
cp -r ~/trading-dashboard/deploy/caddy ~/edge      # a copy, so other projects can add their site files
cd ~/edge
cp .env.example .env && nano .env                   # ACME_EMAIL, TRADING_HOST, TRADING_FRONTEND
docker compose up -d
docker compose logs -f caddy                        # Ctrl+C to stop watching
```

The first certificate is issued when the gateway is up (step 7). If the logs show certificate
errors, port 80 isn't reachable (go back to step 2).

## 7. Deploy Trading Dashboard

1. **Images.** Every push to `main` that passes CI publishes `ghcr.io/arfath-abbas/trading-engine` and `trading-gateway`. The first time, open each package on GitHub (profile → Packages → package → Package settings) and set **visibility to Public**, so the server can pull without a password.
2. **Settings and start:**
   ```bash
   cd ~/trading-dashboard/deploy/trading-dashboard
   cp .env.example .env
   echo "POSTGRES_PASSWORD=$(openssl rand -hex 24)"      # paste these two values into .env
   echo "GATEWAY_JWT_SECRET=$(openssl rand -base64 48)"
   nano .env                                            # also GATEWAY_ALLOWED_ORIGINS (step 8)
   docker compose pull && docker compose up -d
   docker compose ps                                    # all "running"; kafka/redis/postgres "healthy"
   curl -s https://arfath-trading.duckdns.org/api/prices/summary | head -c 200
   ```

## 8. Put the frontend on Vercel

1. Vercel → **Add New → Project** → import `arfath-abbas/Trading-Dashboard`.
2. **Root Directory:** `frontend`. Framework preset: **Other**. Build settings come from `frontend/vercel.json`.
3. **Backend address:** nothing to set if you reserved the DuckDNS name `arfath-trading`: `frontend/vercel.json` already builds with `https://arfath-trading.duckdns.org`. For another name, change it there (or set an environment variable `BACKEND_ORIGIN` in Vercel, which wins over the file; no trailing slash).
4. Deploy. Ours: `trading-dashboard-frontend-seven.vercel.app` (already deployed; the two files below are pre-filled with it).
5. Put that address in the server's settings, then restart:
   - `~/trading-dashboard/deploy/trading-dashboard/.env`: `GATEWAY_ALLOWED_ORIGINS=https://<that-address>`, then `docker compose up -d`
   - `~/edge/.env`: `TRADING_FRONTEND=<that-address>`, then `docker compose up -d` in `~/edge`

Vercel redeploys the frontend on every push to `main`.

## 9. Check it end to end

Open the Vercel address: prices should go live within a second, and "Start demo" should work. From the
laptop, the end-to-end tests can run against the real deployment:

```powershell
cd frontend
$env:E2E_BASE_URL = 'https://<that-address>'; $env:E2E_API_URL = 'https://arfath-trading.duckdns.org'; npm run e2e
```

This creates one demo session. The server allows 10 new sessions per address per hour.

## Updating and rolling back

```bash
cd ~/trading-dashboard && git pull                    # only if deploy files changed
cd deploy/trading-dashboard && docker compose pull && docker compose up -d
```

To go back to an earlier build, set `TAG=<commit sha>` in `.env` (every image is also tagged with its
commit) and run `docker compose up -d`.

## Memory budget (12 GB server)

| Stack | Caps | Measured (laptop, demo rate 1,000 orders/s) |
|---|---|---|
| Caddy | 128 MB | |
| Trading Dashboard | ~3.2 GB: Kafka 768 MB, engine 1 GB, gateway 768 MB, Postgres 512 MB, Redis 128 MB | Kafka 427 MB, engine 375 MB, gateway 454 MB, Postgres 75 MB, Redis 11 MB |
| Invoice-financing platform | to plan | |
| AI document assistant | to plan | |

The JVMs take 75% of their container's cap as heap. Sharing one Kafka/Postgres/Redis between
projects would save memory; decide that when the second project is deployed.

Oracle may reclaim an Always Free server it considers idle: CPU (95th percentile), network *and*
memory all under 20% for 7 days ([summary of the rule](https://dev.to/jadenvo259/oracle-cloud-always-free-arm-limits-in-2026-2-ocpu-12-gb-ram-7-day-idle-rule-and-what-fits-33df)).
Trading Dashboard alone uses only ~11% of the memory, but its bots keep the CPU busy: on the
laptop, about 0.9 of a core at 1,000 orders/s, which is over 20% of 2 cores. Check the CPU graph
in the Oracle console after the first week.

## Add a project

1. Reserve a DuckDNS name and point it at the same IP.
2. Add `~/edge/sites/<project>.caddy` (copy `trading-dashboard.caddy`: name, paths, container name), plus its variables in `~/edge/.env`; then `docker compose up -d` in `~/edge` (a restart picks up new variables).
3. In the project's compose file, join the external `edge` network with only the container Caddy forwards to, and give it a `container_name`. Publish no ports.
4. Keep the project's caps inside the memory budget above.
