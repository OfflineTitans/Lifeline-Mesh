package com.offlinetitans.lifeline.mesh

/** The local identity used by the engine. Android implementation: CryptoManager (Keystore-wrapped key). */
interface Identity {
    val nodeId: String
    val publicKeyB64: String
    fun sign(data: ByteArray): ByteArray
    fun seal(responderEncryptionKey: ByteArray, plaintext: ByteArray): ByteArray
}

data class GeoFix(val latitude: Double, val longitude: Double)

interface LocationSource {
    suspend fun current(): GeoFix?
}
