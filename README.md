# VPN Hotspot – Share VPN (no root)

Share your phone's VPN connection with laptops and other phones over Wi-Fi, without root.

**Flow:** connect your VPN → open VPN Hotspot → START → connect other devices → they browse through the VPN's public IP.

## How it works (and why)

On stock Android, a non-root app **cannot** route the system hotspot's traffic into another app's VPN tunnel. Tethered traffic goes straight out the mobile/Wi-Fi connection and skips the VPN. A `VpnService` can't capture it either, and only one VPN can be active at a time, so this app does **not** use `VpnService` on the host phone.

VPN Hotspot uses the approach that does work without root:

| Part | What it does |
|---|---|
| **Wi-Fi Direct hotspot** (`WifiP2pManager.createGroup` + `WifiP2pConfig.Builder`, Android 10+) | A normal WPA2 Wi-Fi network with your own name and password. Laptops and iPhones join it like any Wi-Fi. |
| **VPN-bound proxy** (HTTP + SOCKS5 on one port, default `8282`) | Listens **only** on the hotspot interface (`192.168.49.1`). Every outgoing socket comes from the VPN `Network`'s socket factory, and every hostname is resolved through `Network.getAllByName()` on the VPN. So both traffic and DNS leave through the VPN. |
| **Kill switch** | If the VPN network disappears, the proxy closes every connection at once. A Wi-Fi Direct group does no NAT or forwarding, so devices have **no** internet path except the proxy. They can't leak around the VPN. |
| **IP verification** | Before sharing, and every 10 min while sharing, the app fetches its public IPv4 through the VPN network and, where the VPN allows, through the direct network. Sharing is refused if the two match (a leak) or if the VPN has no internet. Protection is never shown as active without a successful check. |

### Join mode (Android clients, zero configuration)
Install the same app on the other Android phone, join the `DIRECT-…` Wi-Fi, switch to **Join a hotspot** and tap **CONNECT**. The app starts a local `VpnService` and uses [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) (MIT) to send **all** of that phone's traffic (TCP, UDP, DNS) to the sharing phone's SOCKS5 proxy. The engine's own sockets are excluded from the tunnel and bound to the hotspot Wi-Fi. The proxy supports SOCKS5 UDP ASSOCIATE, with the outgoing UDP socket bound to the VPN network.

### Other devices (manual proxy)
1. Join the `DIRECT-xx-…` Wi-Fi (QR code in the app).
2. Set the proxy to `192.168.49.1:8282`, or the auto-config URL `http://192.168.49.1:8282/proxy.pac`.
3. Open `http://192.168.49.1:8282` (status page) or `api.ipify.org`. Either should show the VPN IP.

## Compatibility and known limitations
- **Android 10+** (minSdk 29). Wi-Fi must be on. Android 10–12 also need Location on (an Android Wi-Fi Direct rule; the app never reads location).
- **The hotspot name must start with `DIRECT-xx-`.** Android requires this for hotspots made without root.
- **TCP only.** Web, apps, streaming and downloads work. **UDP doesn't** (online games, some VoIP/video calls). QUIC falls back to TCP on its own.
- **Proxy setup is needed on each device.** Apps that ignore the system proxy get no internet on the client. That's safe, but those apps won't work.
- **The VPN must cover this app.** If the VPN uses split tunnelling or per-app mode, VPN Hotspot has to be included.
- **Works with any VPN app that creates a normal Android VPN** (WireGuard, OpenVPN, Proton, Mullvad, v2rayNG, etc.), as long as it routes this app. That's expected from how Android works, but it hasn't been tested on every VPN.
- Some manufacturers limit Wi-Fi Direct (client count, 5 GHz). Use 2.4 GHz if a device can't see the network.
- Some devices can't run Wi-Fi Direct and the system hotspot at the same time. Turn the system hotspot off.

## Building
Push to `main`. GitHub Actions fetches hev-socks5-tunnel 2.20.0, builds `VPNHotspot-v1.1.0.apk` and attaches it to a GitHub Release.

Optional permanent signing key: add repo secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Without them each build is signed with a temporary debug key, so installing a newer build may need an uninstall first.

**Changing the developer name:** edit `app/src/main/java/com/vpnhotspot/share/AppConfig.kt`.

## Test checklist
- [ ] Phones from 2+ manufacturers (e.g. Samsung, Xiaomi, Pixel), Android 10, 12, 13, 14+
- [ ] VPN apps: WireGuard, OpenVPN Connect, a commercial VPN, v2rayNG / ProxyFlow
- [ ] Windows laptop, macOS laptop, Android phone, iPhone as clients
- [ ] Client shows the **VPN IP** on api.ipify.org
- [ ] Disconnect the VPN while a client is downloading: the download stops, the client has no internet, and the app shows PAUSED plus an alert
- [ ] Reconnect the VPN: sharing resumes only after the IP is re-verified
- [ ] Screen off for 10+ minutes: sharing continues (set battery to "Unrestricted" if not)
- [ ] A client without the proxy set has no internet (no leak)

## License
Apache License 2.0. See `LICENSE`.
