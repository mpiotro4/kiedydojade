# Deploy

Push to the `prod` branch -> GitHub Actions (`.github/workflows/deploy.yml`) -> SSH to the VPS -> `deploy/deploy.sh`.

One-time setup:

1. Server: `git fetch origin && git checkout prod` in `~/kiedydojade` (the branch must exist on GitHub).
2. Server: `install -m 755 deploy/deploy.sh /usr/local/bin/kiedy-deploy`
3. Your computer: `ssh-keygen -t ed25519 -f gh-deploy -N "" -C github-deploy`
4. Server: append to `~/.ssh/authorized_keys` (one line, with the contents of `gh-deploy.pub`):
   `command="/usr/local/bin/kiedy-deploy",no-port-forwarding,no-agent-forwarding,no-X11-forwarding,no-pty ssh-ed25519 AAAA... github-deploy`
5. GitHub repo secrets: `DEPLOY_HOST`, `DEPLOY_SSH_KEY` (contents of `gh-deploy`), `DEPLOY_KNOWN_HOSTS` (output of `ssh-keyscan -t ed25519 <host>`).
6. Delete the local `gh-deploy` files afterwards.
