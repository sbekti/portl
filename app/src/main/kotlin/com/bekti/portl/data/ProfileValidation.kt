package com.bekti.portl.data

import androidx.annotation.StringRes
import com.bekti.portl.R
import java.net.URI

/** A reason a profile or routing choice cannot be used. Shared by the form and the service. */
enum class ProfileError(@StringRes val message: Int) {
    NameMissing(R.string.error_name_missing),
    DomainMissing(R.string.error_domain_missing),
    DomainInvalid(R.string.error_domain_invalid),
    DomainTooLong(R.string.error_domain_too_long),
    KeyMissing(R.string.error_key_missing),
    KeyInvalid(R.string.error_key_invalid),
    ResolverMissing(R.string.error_resolver_missing),
    ResolverInvalid(R.string.error_resolver_invalid),
    OnlyNoApps(R.string.error_only_no_apps)
}

object ProfileValidation {
    /**
     * The longest domain the pinned dnstt client accepts. It needs 80 bytes of payload in each query name:
     * ((253 - length) * 63 / 64) * 5 / 8 - 13 >= 80. See dnsNameCapacity in dnstt-client/main.go.
     */
    private const val MAX_DOMAIN_LENGTH = 101

    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val publicKey = Regex("[0-9a-f]{64}")

    fun validate(profile: Profile, routing: Routing): ProfileError? = nameProblem(profile.name)
        ?: domainProblem(profile.domain)
        ?: keyProblem(profile.publicKey)
        ?: (if (profile.usesNetworkDns) null else resolverProblem(profile.transport, profile.resolver))
        ?: ProfileError.OnlyNoApps.takeIf { routing.mode == Routing.Mode.Only && routing.packages.isEmpty() }

    fun nameProblem(name: String): ProfileError? = ProfileError.NameMissing.takeIf { name.isBlank() }

    fun domainProblem(domain: String): ProfileError? = when {
        domain.isBlank() -> ProfileError.DomainMissing
        !isDomainValid(domain) -> ProfileError.DomainInvalid
        domain.length > MAX_DOMAIN_LENGTH -> ProfileError.DomainTooLong
        else -> null
    }

    fun keyProblem(key: String): ProfileError? = when {
        key.isBlank() -> ProfileError.KeyMissing
        !publicKey.matches(key) -> ProfileError.KeyInvalid
        else -> null
    }

    fun resolverProblem(transport: Transport, resolver: String): ProfileError? = when {
        resolver.isBlank() -> ProfileError.ResolverMissing
        !isResolverValid(transport, resolver) -> ProfileError.ResolverInvalid
        else -> null
    }

    fun normalizeDomain(value: String): String = value.trim().trimEnd('.').lowercase()

    /** Pasted keys often wrap, so drop all whitespace before checking. */
    fun normalizePublicKey(value: String): String = value.filterNot(Char::isWhitespace).lowercase()

    private fun isDomainValid(domain: String): Boolean {
        if (domain.isEmpty() || domain.length > 253) return false
        val labels = domain.split('.')
        return labels.size >= 2 && labels.all(label::matches)
    }

    private fun isResolverValid(transport: Transport, resolver: String): Boolean {
        val doh = transport == Transport.Doh
        val uri = try {
            URI(if (doh) resolver else "dns://$resolver")
        } catch (_: java.net.URISyntaxException) {
            return false
        }
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawFragment != null) return false
        if (uri.port !in 1..65535 && (!doh || uri.port != -1)) return false
        return if (doh) {
            uri.scheme.equals("https", ignoreCase = true) && !uri.rawAuthority.endsWith(':')
        } else {
            uri.rawAuthority == resolver
        }
    }
}
