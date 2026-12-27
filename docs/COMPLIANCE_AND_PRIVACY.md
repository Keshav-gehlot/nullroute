# NullRoute for Android: privacy, data and permissions

What the app stores, who it talks to, what it asks for, and what is still open before a public release. The same
facts are shown in the app under **Settings › Privacy and your data**; the texts live in
`android/app/src/main/kotlin/io/github/keshavgehlot/nullroute/compliance/ComplianceConfig.kt`, so change both together.

> These are working drafts, not legal advice. Having a privacy notice in the app does not make it compliant with
> any law. See [Before a public release](#before-a-public-release).

## What is stored

Everything stays in the app's private storage on the phone.

| What | Why | Kept |
|---|---|---|
| History, bookmarks, site icons, cookies, open tabs | So pages and suggestions work | Until cleared. Private tabs use a throwaway WebView profile that is emptied when the last of them closes and deleted when the app next starts |
| Names other apps look up, while protection is on | To check them and list them under Activity | In memory only, until protection restarts |
| Blocked and allowed sites, switches | Your settings | Until changed |
| Counts of blocked requests per day | The numbers on the new tab and protection pages | 7 days, plus a total |
| Error log, **off by default** | To see what went wrong | Encrypted (AES-256-GCM, key in the Android Keystore), at most 250 entries, 30 days; switching it off deletes it |
| Record of what was agreed to, and when | Proof of consent | Encrypted, 90 days |
| Google name and email, **only after signing in** | Shown in Settings | Until signing out |

The app takes no part in Android's cloud backup or phone-to-phone transfer (`res/xml/data_extraction_rules.xml`).
**Export everything** writes all of the above to a JSON file the user picks.

## Who it talks to

| Who | When | What they get | Switch |
|---|---|---|---|
| The sites you open | Always | What any browser sends, plus the app's name: WebView adds `X-Requested-With` to every request and has no switch for it | — |
| GitHub (`lists` branch) | Once a day, on Wi-Fi | An IP address | Filter lists › Update automatically |
| GitHub (`lists` branch) | When a site or lookup matches a phishing prefix on the phone | Which of 4,096 slices was fetched, never the name | Warn about dangerous sites |
| Google Safe Browsing, through WebView | When its own local list has a possible match | A partial hash | Warn about dangerous sites |
| The DNS server you chose | While protection is on | Names that aren't blocked | Protect other apps › DNS |
| The search engine you chose | When you search | The search | Search engine |
| DuckDuckGo | While typing, **off by default** | What is typed; never in private tabs | Search suggestions |
| Google | **Only when signing in** | The sign-in | — |
| Your own computer | **Only when syncing**, over the local network | Rules, bookmarks, shield settings; signed (HMAC-SHA256), optionally over pinned TLS | Sync |

There is no NullRoute server, no analytics and no advertising ID. WebView's own usage statistics are switched off in the
manifest (`android.webkit.WebView.MetricsOptOut`).

## Consent

The first screen says what the app does and links the terms and the privacy notice; **Start browsing** records the version
agreed to. The error log, the one thing that needs its own consent, stays
off until switched on. A new version of either text (`POLICY_VERSION`, `TERMS_VERSION`) brings
the screen back.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | It is a browser; the DNS filter needs to know the current network |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | The VPN service that filters other apps |
| `POST_NOTIFICATIONS` | Its notification. Asked for when protection is first switched on, never at start-up |
| `RECEIVE_BOOT_COMPLETED` | Switches protection back on after a restart, if it was on |

Camera, microphone and location requests from sites are refused, and the app itself never asks for them. Copy-protected video
and music need an identifier that Android makes for one site; the app asks you before a site gets it. Downloads go through the
system's download manager and need no storage permission.

## Before a public release

1. Have the terms and the privacy notice reviewed by a lawyer; add the legal entity, its address and jurisdiction.
2. Name a grievance or data-protection contact (GDPR Art. 13, India's DPDP Act s. 8) and check the dates and
   parental-consent rules that apply at that time.
3. Host the privacy notice on a public HTTPS page. Stores require it.
4. Rotate the Google OAuth web client secret that was exposed earlier. (It is not in this repository or its history; the app only needs the client ID.)
5. Create a release signing key and back it up; see [the release checklist](PLAY_STORE_RELEASE_CHECKLIST.md).
