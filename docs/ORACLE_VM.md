# The server (Oracle, free)

One small free computer at Oracle. It collects pictures (HandNavigate) and runs the GPT editor.

| | |
|---|---|
| Name | `handnavigate-browser-core`, in Oracle Cloud, India West (Mumbai), network `handnavigate-vcn`, subnet `worker` |
| Size | VM.Standard.E2.1.Micro, always free: 1 processor, 1 GB memory and 2 GB swap, Ubuntu 24.04 Minimal |
| Address | Oracle console, Compute, Instances, "Public IP". It changes when the server is stopped and started |
| Sign in | `ssh -i ~/.ssh/handnavigate_oracle_20261105 ubuntu@<address>` |
| Open to outside | Only SSH, and only from the owner's own internet address. No web page |

SSH doesn't answer? The internet address of the PC has changed: Oracle console, Networking, `handnavigate-vcn`, subnet `worker`, Security List, allow TCP 22 from the new one.

## What runs there
- **The collector:** `~/handnavigate`, a copy and not a Git checkout. It runs as the user service `handnavigate-browser.service` and starts by itself. Its own page answers only on the server
  itself, at `127.0.0.1:47841`.
- **Its keys:** `~/handnavigate/windows-agent/.env` ([KEYS.md](KEYS.md)).
- **A signed-in browser for Pinterest.** Only a person signs in, never a program. How: `deploy/free-vm/README.md` in `handNavigation`.
- **The GPT editor:** `~/stickerdock-editor/`, three timers, one task at a time, at most 600 MB ([GPT_EDITOR.md](GPT_EDITOR.md)).

There is no room for an AI model of our own. An "A1" server with up to 24 GB is free too, if Mumbai has one left.

## Often needed
```sh
systemctl --user status handnavigate-browser.service      # is the collector running?
systemctl --user restart handnavigate-browser.service     # after an update
systemctl --user list-timers 'stickerdock-editor-*'       # when does GPT run next?
```
- **Prove new topics:** `tools/earn-sticker-topics.sh`. It takes every topic that is switched on and not proven yet, and collects one batch of 20 pictures for each.
- **Update the collector:** copy the new code into `~/handnavigate`, without touching `.env` or the browser's data, then restart the service.
- Oracle may stop a free server that sits idle for 7 days. Then press Start under Compute, Instances.
