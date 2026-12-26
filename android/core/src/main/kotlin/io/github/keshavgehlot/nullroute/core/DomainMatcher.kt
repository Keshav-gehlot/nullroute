package io.github.keshavgehlot.nullroute.core

enum class Verdict(val blocked: Boolean) {
    ALLOWED(false),
    ALLOWED_BY_LIST(false),  // filter-list exception (@@||domain^)
    ALLOWED_BY_USER(false),
    BLOCKED_BY_LIST(true),
    BLOCKED_BY_USER(true),
    /** The name looked harmless but its answer aliased (CNAME) to a tracker. */
    BLOCKED_BY_CNAME(true),
    /** use-application-dns.net: answered NXDOMAIN so Firefox keeps using system DNS. */
    DOH_CANARY(false),
    /** On no list, but the name looks algorithmically generated (opt-in blocking). */
    BLOCKED_BY_HEURISTIC(true),
    /** On a phishing / malware feed, confirmed by a privacy-preserving hash lookup. */
    BLOCKED_BY_REPUTATION(true),
    /** Blocked by the TLS SNI or HTTP Host of a connection (full-tunnel mode). */
    BLOCKED_BY_SNI(true),
    /** On a list, but an ad *loader* that sites probe to detect ad blockers; let through on purpose. */
    ALLOWED_FOR_COMPAT(false),
}

/**
 * Suffix matcher: an entry for "example.com" also covers "ads.example.com".
 * Lookup walks the name's parent domains, so cost is O(labels) probes
 * regardless of list size (~140k domains).
 *
 * Precedence: user allow > user block > list allow > list block.
 */
class DomainMatcher(
    private val listBlocked: HostSet,
    private val listAllowed: HostSet = HostSet.EMPTY,
    private val userBlocked: HostSet = HostSet.EMPTY,
    private val userAllowed: HostSet = HostSet.EMPTY,
    private val cnameTargets: HostSet = HostSet.EMPTY,
    /** Exact hostnames unblocked to avoid ad-blocker detection (compat.txt). */
    private val compat: HostSet = HostSet.EMPTY,
) {
    constructor(
        listBlocked: Set<String>, listAllowed: Set<String> = emptySet(), userBlocked: Set<String> = emptySet(),
        userAllowed: Set<String> = emptySet(), cnameTargets: Set<String> = emptySet(), compat: Set<String> = emptySet(),
    ) : this(HostSet.of(listBlocked), HostSet.of(listAllowed), HostSet.of(userBlocked), HostSet.of(userAllowed), HostSet.of(cnameTargets), HostSet.of(compat))

    val size: Int get() = listBlocked.size

    fun verdict(name: String): Verdict {
        if (name.isEmpty()) return Verdict.ALLOWED
        if (userAllowed.covers(name)) return Verdict.ALLOWED_BY_USER
        if (userBlocked.covers(name)) return Verdict.BLOCKED_BY_USER
        if (listAllowed.covers(name)) return Verdict.ALLOWED_BY_LIST
        if (listBlocked.covers(name)) return Verdict.BLOCKED_BY_LIST
        return Verdict.ALLOWED
    }

    /** Exact-name match only: a loader host, never its siblings or parent. */
    fun isCompat(name: String): Boolean = compat.has(name.lowercase().trimEnd('.'))

    /**
     * Should a lookup be blocked because its answer aliases to [target]?
     * Uses the normal lists plus trackers known to hide behind CNAMEs, but a
     * user or list allow rule for the target still wins.
     */
    fun blocksCnameTarget(target: String): Boolean {
        val v = verdict(target)
        if (v == Verdict.ALLOWED_BY_USER || v == Verdict.ALLOWED_BY_LIST) return false
        return v.blocked || cnameTargets.covers(target)
    }

    companion object {
        private val DOMAIN = Regex("^(?=.{1,253}$)(?!-)[a-z0-9-]{1,63}(?:\\.(?!-)[a-z0-9-]{1,63})+$")

        fun isValidDomain(d: String) = DOMAIN.matches(d)

        /** Normalises user input such as "https://www.Example.com/path". */
        fun normalize(input: String): String? {
            var s = input.trim().lowercase()
            s = s.substringAfter("://").substringBefore('/').substringBefore(':').trimEnd('.')
            s = s.removePrefix("*.")
            return s.takeIf { isValidDomain(it) }
        }
    }
}
