# Server setup

Portl needs a server that answers DNS queries for a domain you control, unwraps the
tunnel, and sends the traffic to the Internet through a SOCKS5 proxy. The
[`ghcr.io/sbekti/dnstt-server`](https://github.com/sbekti/docker-images/tree/main/images/dnstt-server)
image contains both parts: dnstt-server, and Dante limited to public addresses.

Replace these placeholders:

| Placeholder | What it is |
|---|---|
| `t.example.com` | The tunnel domain. Short names leave more room for data. Keep it private. |
| `tns.example.com` | The name server for the tunnel domain. It must be outside `t.example.com`. |
| `203.0.113.2` | The server's public IPv4 address. |

## 1. What you need

- A domain whose DNS records you control.
- A Linux host with Docker and a public IPv4 address that accepts UDP port 53.
- Portl on the phone.

The tunnel carries TCP only. No port other than UDP 53 needs to be public.

## 2. DNS records

| Name | Type | Value |
|---|---|---|
| `tns.example.com` | A | `203.0.113.2` |
| `t.example.com` | NS | `tns.example.com` |

If the provider proxies records, as Cloudflare can, turn the proxy off for the A record.
After propagation, both commands return the records:

```sh
dig NS t.example.com @1.1.1.1 +short
dig A tns.example.com @1.1.1.1 +short
```

## 3. Generate the key pair

```sh
mkdir dnstt && cd dnstt
sudo install -d -o 10001 -g 10001 -m 0700 keys
docker run --rm -v "$PWD/keys:/keys" ghcr.io/sbekti/dnstt-server:v0.1.0 \
  -gen-key -privkey-file /keys/server.key -pubkey-file /keys/server.pub
docker run --rm -v "$PWD/keys:/keys" --entrypoint cat ghcr.io/sbekti/dnstt-server:v0.1.0 /keys/server.pub
```

The second command prints the 64-character public key for Portl. The files belong to
the image's user (UID 10001). **Never copy `server.key` to the phone.**

## 4. Run the server

Save as `compose.yaml` next to `keys/`, set the tunnel domain, and start it with
`docker compose up -d`:

```yaml
services:
  dante:
    image: ghcr.io/sbekti/dnstt-server:v0.1.0
    entrypoint: [sockd, -f, /etc/sockd.conf, -p, /tmp/sockd.pid]
    ports: ["53:5300/udp"]
    read_only: true
    tmpfs: [/tmp]
    cap_drop: [ALL]
    security_opt: [no-new-privileges:true]
    restart: unless-stopped
  dnstt:
    image: ghcr.io/sbekti/dnstt-server:v0.1.0
    network_mode: service:dante
    command: [-udp, ":5300", -privkey-file, /keys/server.key, t.example.com, "127.0.0.1:1080"]
    volumes: ["./keys:/keys:ro"]
    read_only: true
    cap_drop: [ALL]
    security_opt: [no-new-privileges:true]
    restart: unless-stopped
```

The two containers share one network namespace, so dnstt-server reaches Dante on
`127.0.0.1:1080` and nothing else can. On Kubernetes, run the same two containers in one
pod and expose UDP 5300; add a network policy that allows egress only to public
addresses.

Allow UDP 53 in the host and cloud firewalls. Check that the server answers:

```sh
dig @203.0.113.2 test.t.example.com TXT
```

An `NXDOMAIN` reply means dnstt-server is reachable; it answers this way to anything that
is not tunnel data. A timeout means a firewall or the port mapping is dropping UDP 53.

## 5. Add the server to Portl

In **Settings > Server**:

| Field | Value |
|---|---|
| Name | Any name, such as `Home` |
| Tunnel domain | `t.example.com` |
| Server public key | The key from step 3 |
| Transport and DNS server | One of the rows below |

| Transport | DNS server |
|---|---|
| UDP | `1.1.1.1:53` |
| DoT | `one.one.one.one:853` |
| DoH | `https://cloudflare-dns.com/dns-query` |

Plain UDP is fastest and easiest to block. DoT and DoH resist blocking but add latency.
On restrictive networks such as planes, try UDP with **Use this network's DNS server**.
Connect, open a page in a routed app, and check that the public IP is the server's.

## 6. Troubleshooting

| Symptom | Check |
|---|---|
| The `dig @203.0.113.2` check times out | Firewalls, the `53:5300/udp` mapping, and `docker compose logs dnstt`. |
| Portl cannot connect | Run **Settings > Diagnostics**. A route passes only when your server answers through it. |
| Direct queries work but Portl cannot connect | `dig NS t.example.com @1.1.1.1`; wait for propagation. To skip delegation, use UDP with DNS server `203.0.113.2:53`. |
| Connected but pages do not load | `docker compose logs dante`. Dante refuses private and link-local destinations by design. |
| Works on one network only | Try DoT or DoH; some networks block or rewrite UDP 53. |
| Key rejected | The key is 64 hex characters, with no spaces or quotes. |

## 7. Security

- dnstt authenticates the server to the client but not the client to the server. Anyone
  who learns the tunnel domain and public key can use the proxy. Keep both private, and
  do not share screenshots of the server form.
- Dante allows CONNECT only to public IPv4 addresses, so tunnel users cannot reach the
  host's loopback, private networks, or cloud metadata. Keep that limit when you change
  the configuration.
- Run the server only while you need it, and keep the host patched. If the key may have
  leaked, rotate the key pair and update Portl.
