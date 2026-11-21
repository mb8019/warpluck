# Portainer GHCR automatic deployment

The existing `docker-compose.yml` and tar deployment stay available. This deployment uses only `image:` on the NAS.

## Release flow

1. A push to `main` starts CI (or run CI manually on `main`).
2. Backend tests, frontend build, release-rendering tests, and Docker builds must pass.
3. GitHub Actions publishes `ghcr.io/mb8019/devops-backend:sha-<commit>` and `ghcr.io/mb8019/devops-frontend:sha-<commit>` using `GITHUB_TOKEN`.
4. After both images succeed, CI updates only `deploy/portainer/docker-compose.yml` on `portainer-live`. Both image references contain the same source commit.
5. Portainer polls that branch and deploys the new release. No inbound webhook or NAS build is required.

A failed build does not change the deployment branch. A superseded source commit does not overwrite the latest release. Runtime secrets stay in Portainer and never enter Git or images. Publishing requires repository Actions permission for `packages: write` and deployment-branch updates require `contents: write` (declared in CI).

## Initial Portainer setup

- Docker Standalone environment; current NAS environment ID is 2.
- Reuse the existing authenticated `GHCR` registry connection.
- Git repository: `https://github.com/mb8019/devops.git`, private repository read credentials required.
- Repository reference: `refs/heads/portainer-live`.
- Compose path: `deploy/portainer/docker-compose.yml`.
- Enable GitOps polling every 5 minutes. Force redeployment and forced image re-pull are unnecessary: each release has new immutable tags and a new Git commit.
- Preserve the current Stack variables, especially `POSTGRES_PASSWORD` and `ANTHROPIC_API_KEY`.
- Optional: set `WARPLUCK_DISCORD_WEBHOOK_URL` (a Discord channel webhook, treat it as a secret) to post new redeem codes and Blue Archive and Eternal Return coupons on the day they appear, and again the day before they expire. `WARPLUCK_DISCORD_ROLES` (for example `wuwa=123…,bluearchive=456…`; games: genshin, starrail, zzz, wuwa, bluearchive, eternalreturn, limbus) mentions a Discord role in each game's message, `WARPLUCK_SITE_URL` adds links to the site, and `WARPLUCK_NOTIFY_CRON` (default `0 0/30 9-23 * * *`: every 30 minutes from 9:00 to 23:30, Korea time; each check runs 5 minutes after the scheduled time so notices posted on the hour are already listed) changes when it checks (Eternal Return coupons are also checked on their own every 10 minutes from 9:00 to 23:00 by default; `WARPLUCK_NOTIFY_ETERNALRETURN_CRON` changes that, empty turns the extra check off). The same webhook also gets new character reveals for Genshin Impact, Honkai: Star Rail and Zenless Zone Zero (HoYoLAB official news) and Wuthering Waves (its Korean YouTube channel's RSS feed), mentioning each game's role (`WARPLUCK_CHARACTER_REVEALS_ENABLED=false` turns it off; needs outbound access to `bbs-api-os.hoyolab.com` and `www.youtube.com`), and the same webhook also gets new Limbus Company YouTube videos (Project Moon's official channel, checked every 10 minutes from 9:00 to 23:00; `WARPLUCK_LIMBUS_VIDEOS_ENABLED=false` turns it off) and a new Walpurgis Night announcement once (`WARPLUCK_WALPURGIS_ALERTS_ENABLED=false` turns it off), plus Limbus Company in-game mail rewards (Lunacy compensation read from the Korean version of Project Moon's Steam announcements every 30 minutes, announced once, again on the day it becomes claimable when the notice came out in advance, and again the day before the mail deadline; `WARPLUCK_LIMBUS_REWARD_ALERTS_ENABLED=false` turns the alert off, `WARPLUCK_LIMBUS_REWARDS_ENABLED=false` turns it off entirely; needs outbound access to `store.steampowered.com`). The backend container (not the `warpluck` web container) logs `discord code notifications on (...)` at startup when this works, or `discord notifications off: WARPLUCK_DISCORD_WEBHOOK_URL is not set` when the variable did not reach it (add it to the stack's environment variables and redeploy). The special broadcast page (`#genshin/broadcasts` etc.) reads version broadcast notices from HoYoLAB's official news (Genshin, Star Rail, ZZZ), the Blue Archive KR forum and, for Blue Archive JP, only the fes/anniversary broadcasts on bluearchive.jp, plus the live streams scheduled on each game's official YouTube channel (RSS, plus the video page for the start time; Wuthering Waves has no notices, so YouTube is its only source) every 30 minutes (`WARPLUCK_BROADCASTS_ENABLED=false` turns it off; needs outbound access to `bbs-api-os.hoyolab.com`, `www.youtube.com`, `forum.nexon.com` and `api-web.bluearchive.jp`), and the same webhook announces each broadcast once when it starts, mentioning that game's role (`WARPLUCK_BROADCAST_ALERTS_ENABLED=false` turns the alert off). The Guilty Gear -Strive- news page (`#ggst/news`) reads Arc System Works' official Steam announcements every 30 minutes (no Discord alerts; `WARPLUCK_GGST_NEWS_ENABLED=false` turns it off; needs outbound access to `api.steampowered.com`). The Limbus Company page (`#limbus`) reads Steam news and the official YouTube channel every 30 minutes (`WARPLUCK_LIMBUS_ENABLED=false` turns it off); the server needs outbound access to `api.steampowered.com` and `www.youtube.com`. YouTube's public RSS feed sometimes returns 404 for hours, so setting `WARPLUCK_YOUTUBE_API_KEY` (a free YouTube Data API v3 key, treat it as a secret; needs outbound access to `www.googleapis.com`) is recommended: the video list then comes from the official API, with the RSS feed as the fallback. The backend logs `discord youtube notifications on (..., youtube api)` when the key is in use.
- Keep frontend container name `warpluck` for the existing reverse proxy route.
- Reuse external database volume `warpluck_db-data` and external network `proxy`.

The branch is created by the first successful CI publish on main. Wait for this before changing the running Stack. An existing Web editor Stack must be migrated to a Git-managed Stack: save its Compose and environment, back up the database, remove the old Stack without deleting volumes, then create the Git Stack with the same name and variables. Do not run two databases against the same volume.

## Checks and rollback

Check that all three containers are healthy and test `/api/games` through the normal site URL. Portainer accepting a deployment does not mean startup has completed.

To roll back application images, revert the release-manifest commit on `portainer-live`, or stop GitOps polling and restore a prior tested image pair. Database migrations are not automatically rolled back; take a database backup before changes that migrate data. The `postgres:17-alpine` image is not updated by the application publishing jobs.

The legacy server-side `deploy/auto-update.sh` rebuilds sources. Do not enable its cron job for the same Stack while using this Portainer GitOps deployment.

References: [Portainer GitOps](https://docs.portainer.io/user/docker/stacks/add#gitops-updates), [GHCR publishing](https://docs.github.com/en/actions/tutorials/publish-packages/publish-docker-images).