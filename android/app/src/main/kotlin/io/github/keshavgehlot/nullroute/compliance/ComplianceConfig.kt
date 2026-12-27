package io.github.keshavgehlot.nullroute.compliance

object AppComplianceConfig {
    const val APP_NAME = "NullRoute"
    const val PACKAGE_NAME = "io.github.keshavgehlot.nullroute"
    const val POLICY_VERSION = "2026-12-27.1"
    const val TERMS_VERSION = "2026-12-27.1"
    const val PREFS_KEY_ALIAS = "nullroute_compliance_aes_gcm_v1"
    const val WORK_NAME = "nullroute_compliance_maintenance"
    const val RETENTION_DIAGNOSTICS_DAYS = 30
    const val RETENTION_AUDIT_DAYS = 90

    val dataCategories = listOf(
        DataCategory(
            "Browsing", "History, bookmarks, site icons, cookies and open tabs, so pages and suggestions work.",
            kept = "until you clear it. Private tabs keep nothing.",
            shared = "the sites you open. What you type goes to DuckDuckGo only if you turn suggestions on.",
        ),
        DataCategory(
            "What other apps look up", "The names your apps ask for while protection is on, so they can be checked and listed under Activity.",
            kept = "in memory only, until protection restarts.",
            shared = "the DNS server you chose, for names that aren't blocked.",
        ),
        DataCategory(
            "Your rules and settings", "Sites you blocked or allowed, and your switches.",
            kept = "until you change them.",
            shared = "your own computer, if you sync with it.",
        ),
        DataCategory(
            "Error log", "What went wrong and when. Off unless you turn it on.",
            kept = "encrypted, for 30 days. Turning it off deletes it.",
            shared = "no one.",
        ),
        DataCategory(
            "Google account", "Your name and email in Settings, if you sign in.",
            kept = "until you sign out.",
            shared = "Google.",
        ),
    )

    val termsSections = listOf(
        DocSection("What it is", "NullRoute is a web browser and an on-device filter for ads, trackers and dangerous sites. Use it on devices you own or look after."),
        DocSection("Your part", "You decide which sites to open, block or allow, and you're responsible for those choices. Keep your sync pairing code to yourself."),
        DocSection("What it can't promise", "Blocking relies on public filter lists and page fixes. Some ads, mostly ones built into the video itself, can still appear, and a site may misbehave until you change its shield settings."),
        DocSection("Fair use", "Don't use NullRoute to look into other people's traffic without their permission, or to break the law."),
        DocSection("Stopping", "There is no account. You can erase your data or uninstall NullRoute at any time."),
        DocSection("Licence", "NullRoute is free software under the GPL-3.0 and comes without any warranty."),
    )

    // Before a public release: have both texts reviewed by a lawyer, and add the legal entity, its address and
    // a grievance / data protection contact (GDPR Art. 13, DPDP Act s.8). See docs/PLAY_STORE_RELEASE_CHECKLIST.md.
    val privacySections = listOf(
        DocSection("What stays on this phone", "Pages you visit, bookmarks, site icons, open tabs, your rules and your settings. You can delete them at any time. Private tabs store none of it, and what other apps look up is only kept in memory."),
        DocSection("What leaves it", "The sites you open, your search engine and your DNS server get what they need to answer you. Sites can also see that the browser is NullRoute: Android's web engine names the app in its requests and has no switch for that. Filter lists are downloaded from GitHub, which sees your IP address like any site would. When a site looks like one on the phishing list, a slice of that list is fetched to make sure: GitHub learns which of 4,096 slices, never the site's name. With \"Warn about dangerous sites\" on, Android also asks Google Safe Browsing, again with partial fingerprints instead of addresses."),
        DocSection("Only if you ask for it", "Search suggestions send what you type to DuckDuckGo. Signing in contacts Google. Sync talks to your own computer over your Wi-Fi. All three are off until you use them."),
        DocSection("No server, no profile", "NullRoute has no server that receives your data, no analytics and no advertising. The check for machine-made addresses scores the address on your phone, not you, and can be turned off."),
        DocSection("Your rights", "Laws such as the GDPR and India's DPDP Act let you see, copy, correct and erase your data, and take back consent. You can do all of that yourself under Settings › Privacy and your data."),
    )
}
