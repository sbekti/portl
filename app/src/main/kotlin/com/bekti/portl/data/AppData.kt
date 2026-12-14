package com.bekti.portl.data

import kotlinx.serialization.Serializable

@Serializable
data class AppData(val version: Int = VERSION, val server: Profile? = null, val routing: Routing = Routing()) {
    companion object {
        const val VERSION = 2
    }
}
