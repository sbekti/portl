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
    const val MAX_DOMAIN_LENGTH = 101

    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val publicKey = Regex("[0-9a-f]{64}")

    fun validate(profile: Profile, routing: Routing): ProfileError? {
        if (profile.name.isBlank()) return ProfileError.NameMissing
        if (profile.domain.isBlank()) return ProfileError.DomainMissing
        if (!isDomainValid(profile.domain)) return ProfileError.DomainInvalid
        if (profile.domain.length > MAX_DOMAIN_LENGTH) return ProfileError.DomainTooLong
        if (profile.publicKey.isBlank()) return ProfileError.KeyMissing
        if (!isPublicKeyValid(profile.publicKey)) return ProfileError.KeyInvalid
        if (!profile.usesNetworkDns) {
            if (profile.resolver.isBlank()) return ProfileError.ResolverMissing
            if (!isResolverValid(profile.transport, profile.resolver)) return ProfileError.ResolverInvalid
        }
        if (routing.mode == Routing.Mode.Only && routing.packages.isEmpty()) return ProfileError.OnlyNoApps
        return null
    }

    fun normalizeDomain(value: String): String = value.trim().trimEnd('.').lowercase()

    /** Pasted keys often wrap, so drop all whitespace before checking. */
    fun normalizePublicKey(value: String): String = value.filterNot(Char::isWhitespace).lowercase()

    fun isDomainValid(domain: String): Boolean {
        if (domain.isEmpty() || domain.length > 253) return false
        val labels = domain.split('.')
        return labels.size >= 2 && labels.all(label::matches)
    }

    fun isPublicKeyValid(key: String): Boolean = publicKey.matches(key)

    fun isResolverValid(transport: Transport, resolver: String): Boolean {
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
