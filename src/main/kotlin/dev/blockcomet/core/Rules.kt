package dev.blockcomet.core

object Rules {
    /** Mojang semantics: no rules means allowed; otherwise the last matching rule decides, default is disallow. */
    fun allowed(rules: List<Rule>?, p: Platform): Boolean {
        if (rules.isNullOrEmpty()) return true
        var result = false
        for (r in rules) if (matches(r, p)) result = r.action == "allow"
        return result
    }

    private fun matches(r: Rule, p: Platform): Boolean {
        r.os?.name?.let { if (it != p.os) return false }
        r.os?.arch?.let { if (it != p.arch) return false }
        r.features?.forEach { (k, v) -> if ((k in p.features) != v) return false }
        return true
    }
}
