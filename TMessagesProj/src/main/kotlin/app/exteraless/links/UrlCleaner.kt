package app.exteraless.links

class UrlCleaner internal constructor(rules: List<AdGuardRule>) {

    private val genericLiterals = HashSet<String>()
    private val hostRules = HashMap<String, MutableList<AdGuardRule>>()
    private val fallbackRules = ArrayList<AdGuardRule>()

    init {
        for (rule in rules) {
            val m = rule.urlMatcher
            when {
                m is UrlMatcher.Host && m.hostRegex == null ->
                    hostRules.getOrPut(m.host) { ArrayList(2) }.add(rule)
                rule.domainInclude.isNotEmpty() -> {
                    for (domain in rule.domainInclude.toSet()) {
                        hostRules.getOrPut(domain) { ArrayList(2) }.add(rule)
                    }
                }
                m is UrlMatcher.Any && !rule.exception && rule.domainExclude.isEmpty() &&
                    rule.paramMatcher is ParamMatcher.Literal ->
                    genericLiterals.add(rule.paramMatcher.name)
                else -> fallbackRules.add(rule)
            }
        }
        fallbackRules.trimToSize()
    }

    fun clean(url: String): String {
        val parsed = ParsedUrl.parse(url) ?: return url
        if (!parsed.hadQuery) return url

        val host = parsed.host.lowercase()
        val pathAndQuery by lazy(LazyThreadSafetyMode.NONE) { parsed.pathAndQuery }
        val applicable = ArrayList<AdGuardRule>()
        var from = 0
        while (true) {
            hostRules[if (from == 0) host else host.substring(from)]?.let { candidates ->
                for (rule in candidates) {
                    if (rule.matchesUrl(host, pathAndQuery, url)) applicable.add(rule)
                }
            }
            val dot = host.indexOf('.', from)
            if (dot < 0) break
            from = dot + 1
        }
        for (rule in fallbackRules) {
            if (rule.matchesUrl(host, pathAndQuery, url)) applicable.add(rule)
        }
        if (applicable.isEmpty() && genericLiterals.isEmpty()) return url
        if (applicable.any { it.exception && it.paramMatcher is ParamMatcher.All }) return url

        val (exceptions, removals) = applicable.partition { it.exception }

        val kept = ArrayList<Pair<String, String?>>(parsed.params.size)
        var droppedAny = false
        for (param in parsed.params) {
            val (k, v) = param
            val remove = (k in genericLiterals || removals.any { it.paramMatcher.matches(k, v) }) &&
                exceptions.none { it.paramMatcher.matches(k, v) }
            if (remove) droppedAny = true else kept.add(param)
        }

        val stripDelim = kept.isEmpty() && removals.any { it.paramMatcher is ParamMatcher.All }

        if (!droppedAny && !stripDelim) return url
        return parsed.rebuild(kept)
    }

    companion object {
        fun fromAdGuardFilter(text: String): UrlCleaner {
            val rules = text.lineSequence().mapNotNull(AdGuardRuleParser::parse).toList()
            return UrlCleaner(rules)
        }
    }
}

private fun AdGuardRule.matchesUrl(host: String, pathAndQuery: String, fullUrl: String): Boolean {
    if (domainInclude.isNotEmpty() && domainInclude.none { hostMatches(host, it) }) return false
    if (domainExclude.any { hostMatches(host, it) }) return false
    return when (val m = urlMatcher) {
        is UrlMatcher.Any -> true
        is UrlMatcher.FullRegex -> m.regex.containsMatchIn(fullUrl)
        is UrlMatcher.Host -> {
            val hostOk = m.hostRegex?.matches(host) ?: hostMatches(host, m.host)
            hostOk && (m.pathRegex == null || m.pathRegex.containsMatchIn(pathAndQuery))
        }
    }
}

private fun hostMatches(host: String, rule: String): Boolean = host == rule || host.endsWith(".$rule")

internal class ParsedUrl private constructor(
    val host: String,
    val params: List<Pair<String, String?>>,
    val hadQuery: Boolean,
    private val scheme: String,
    private val authority: String,
    private val path: String,
    private val fragment: String?,
) {
    val pathAndQuery: String
        get() = if (!hadQuery) path else "$path?${rebuildQuery(params)}"

    fun rebuild(keptParams: List<Pair<String, String?>>): String = buildString {
        append(scheme).append("://").append(authority).append(path)
        if (keptParams.isNotEmpty()) append('?').append(rebuildQuery(keptParams))
        if (fragment != null) append('#').append(fragment)
    }

    companion object {
        fun parse(url: String): ParsedUrl? {
            val schemeEnd = url.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = url.substring(0, schemeEnd)
            val afterScheme = url.substring(schemeEnd + 3)

            val fragIdx = afterScheme.indexOf('#')
            val beforeFrag = if (fragIdx < 0) afterScheme else afterScheme.substring(0, fragIdx)
            val fragment = if (fragIdx < 0) null else afterScheme.substring(fragIdx + 1)

            val qIdx = beforeFrag.indexOf('?')
            val authAndPath = if (qIdx < 0) beforeFrag else beforeFrag.substring(0, qIdx)
            val query = if (qIdx < 0) "" else beforeFrag.substring(qIdx + 1)

            val pathStart = authAndPath.indexOf('/')
            val authority = if (pathStart < 0) authAndPath else authAndPath.substring(0, pathStart)
            val path = if (pathStart < 0) "" else authAndPath.substring(pathStart)

            val hostPort = authority.substringAfterLast('@')
            val host = hostPort.substringBefore(':')
            if (host.isEmpty()) return null

            return ParsedUrl(
                host = host,
                params = if (query.isEmpty()) emptyList() else parseQuery(query),
                hadQuery = qIdx >= 0,
                scheme = scheme,
                authority = authority,
                path = path,
                fragment = fragment,
            )
        }

        private fun parseQuery(q: String): List<Pair<String, String?>> =
            q.split('&').mapNotNull { piece ->
                if (piece.isEmpty()) return@mapNotNull null
                val eq = piece.indexOf('=')
                if (eq < 0) piece to null
                else piece.substring(0, eq) to piece.substring(eq + 1)
            }

        private fun rebuildQuery(params: List<Pair<String, String?>>): String =
            params.joinToString("&") { (k, v) -> if (v == null) k else "$k=$v" }
    }
}
