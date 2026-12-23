package io.github.keshavgehlot.nullroute.compliance

import android.Manifest
import android.os.Build

object AppComplianceConfig {
    const val APP_NAME = "NullRoute"
    const val PACKAGE_NAME = "io.github.keshavgehlot.nullroute"
    const val POLICY_VERSION = "2026-12-23.1"
    const val TERMS_VERSION = "2026-12-23.1"
    const val PREFS_KEY_ALIAS = "nullroute_compliance_aes_gcm_v1"
    const val WORK_NAME = "nullroute_compliance_maintenance"
    const val RETENTION_DIAGNOSTICS_DAYS = 30
    const val RETENTION_AUDIT_DAYS = 90
    const val FOREGROUND_SERVICE_DESCRIPTION =
        "Local DNS/SNI VPN firewall (VpnService, specialUse). Runs only when you tap Enable protection and shows a persistent notification."

    val dataCategories = listOf(
        DataCategory(
            name = "DNS & Browser Filtering State",
            purpose = "Block ad, tracker, and threat domains locally on-device; keep recent DNS lookup log in RAM only.",
            legalBasis = "Contract / Legitimate Interest (core app function requested by user)",
            storage = "RAM (query log) & private SharedPreferences (rules/bookmarks)",
            retention = "RAM cleared on restart; user rules retained until deleted",
            thirdParties = "None (optional DNS upstream selected by you receives allowed DNS lookups)",
        ),
        DataCategory(
            name = "LAN Sync Snapshot (Optional)",
            purpose = "Synchronize your rules, bookmarks, and shield preferences with your own Desktop browser over local Wi-Fi.",
            legalBasis = "Explicit user action / consent",
            storage = "Local disk on phone & your Desktop (HMAC-SHA256 authenticated)",
            retention = "Until you delete rules/bookmarks or uninstall",
            thirdParties = "None (zero cloud relay)",
        ),
        DataCategory(
            name = "Operational Diagnostics (Opt-in)",
            purpose = "Record anonymized service start/stop events, list update status, and error codes locally for troubleshooting.",
            legalBasis = "Consent (GDPR Art. 6(1)(a) / DPDP Act s.6)",
            storage = "Android Keystore AES-256-GCM encrypted local vault",
            retention = "30 days rolling window, or immediately erased on withdrawal",
            thirdParties = "None (no remote telemetry server is bundled in this build)",
        ),
        DataCategory(
            name = "Optional Google Account Profile",
            purpose = "Optional Credential Manager sign-in displaying name/email inside Settings.",
            legalBasis = "Consent (optional; core app works 100% offline without sign-in)",
            storage = "Private app SharedPreferences",
            retention = "Until you tap Sign out",
            thirdParties = "Google Identity (only if you initiate sign-in)",
        ),
    )

    val permissions: List<PermissionRationale>
        get() = buildList {
            if (Build.VERSION.SDK_INT >= 33) {
                add(
                    PermissionRationale(
                        permission = Manifest.permission.POST_NOTIFICATIONS,
                        title = "Notifications",
                        why = "Required on Android 13+ to display the persistent local VPN protection status notification.",
                        requiredForCore = false,
                    ),
                )
            }
        }

    val termsSections = listOf(
        DocSection(
            "1. Application Usage Terms",
            "NullRoute is a local, on-device DNS/SNI filtering tool and private browser. Use it only on devices you own or are authorized to manage.",
        ),
        DocSection(
            "2. User Responsibilities",
            "You are responsible for custom allow/block rules, LAN sync pairing tokens, and verifying any websites you choose to visit or unblock.",
        ),
        DocSection(
            "3. Service Limitations",
            "Ad and tracker blocking relies on community filter lists (EasyList, EasyPrivacy, StevenBlack, HaGeZi) and client-side scriptlets. Some sites or server-side video ads may still display or change behavior over time.",
        ),
        DocSection(
            "4. Acceptable Usage",
            "Do not repurpose NullRoute to intercept third-party communications without authorization or violate applicable laws.",
        ),
        DocSection(
            "5. Account & Termination",
            "No account is required. You may stop using NullRoute, revoke permissions, erase local data, or uninstall the app at any time.",
        ),
        DocSection(
            "6. Draft Notice (Legal Review Required)",
            "These terms are a technical template for pre-production testing and must be reviewed and finalized with legal counsel (liability cap, jurisdiction, entity details) before public distribution.",
        ),
    )

    val privacySections = listOf(
        DocSection(
            "What We Collect & Why",
            "NullRoute is local-first. DNS lookup logs stay in RAM only. Optional diagnostic/analytics events (off by default) are stored strictly in an encrypted on-device vault using Android Keystore AES-256-GCM.",
        ),
        DocSection(
            "Storage, Retention & International Transfers",
            "Filter rules, bookmarks, consent records, and opt-in diagnostics remain on your device. No remote telemetry server is bundled. Optional DNS upstream queries and optional Google Sign-In contact the third-party provider you choose.",
        ),
        DocSection(
            "GDPR & India DPDP Act 2023 Rights",
            "You can review active consents, withdraw optional consent anytime, export a JSON copy of locally stored compliance data, log correction requests, and erase collected local data directly inside the Privacy Dashboard.",
        ),
        DocSection(
            "Automated Decision-Making & Breach Handling",
            "Heuristic DGA scoring runs locally on-device with no profiling or legal effects and can be toggled off. Security incidents affecting any future backend must follow GDPR 72-hour and DPDP breach-notification obligations.",
        ),
        DocSection(
            "Grievance & DPO Contact (Pending Production Setup)",
            "Before public release, populate your legal entity name, registered address, Data Protection Officer / Grievance Officer email, and verified DPDP Rules commencement checklist.",
        ),
    )
}
