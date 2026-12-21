package com.example.hacallback.auth

/** How registering this phone with Home Assistant went. */
data class Registration(
    /** This phone's assist satellite entity (what actions target), once added. */
    val entityId: String? = null,
    /** The push relay in use; none when Home Assistant sends pushes itself. */
    val relayHost: String? = null,
    /** Why the relay couldn't be used; the phone was added without push. */
    val relayError: String? = null,
    /** Firebase is set up in this build and gave a push token. */
    val hasPushToken: Boolean = false,
    /** Home Assistant's instance id (integration 0.17+). */
    val homeId: String? = null,
    /** The home's name (integration 0.17+). */
    val homeName: String? = null,
    /** Who this phone is signed in as (integration 0.17+). */
    val userName: String? = null,
)

/** What Settings shows, and whether to offer Retry. */
data class RegistrationStatus(
    val text: String,
    val failed: Boolean,
    val entityId: String? = null,
    /** What Homes shows as the push relay; null until registered. */
    val relay: String? = null,
) {
    /** The last registration reached Home Assistant. */
    val registered: Boolean get() = relay != null

    companion object {
        val NOT_REGISTERED = RegistrationStatus("Not registered", failed = false)
        const val NO_RELAY = "None: Home Assistant sends calls itself"

        fun of(result: Registration): RegistrationStatus {
            val text = when {
                !result.hasPushToken -> "Registered, but push isn't set up (no Firebase config)"
                result.relayError != null ->
                    "Registered, but calls can't reach this phone yet: the push relay " +
                        "(${result.relayHost ?: "unknown"}) didn't answer. ${result.relayError}"
                else -> "Ready to receive calls"
            }
            return RegistrationStatus(
                text,
                failed = result.relayError != null,
                entityId = result.entityId,
                relay = result.relayHost ?: NO_RELAY,
            )
        }

        fun of(error: Exception): RegistrationStatus = when {
            error is HttpException && error.status == 404 ->
                RegistrationStatus("Install the Callback integration in Home Assistant", failed = true)
            else -> RegistrationStatus("Registration failed: ${error.message ?: error}", failed = true)
        }
    }
}
