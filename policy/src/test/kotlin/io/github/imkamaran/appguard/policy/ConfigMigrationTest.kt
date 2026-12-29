package io.github.imkamaran.appguard.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Configs written by earlier builds must keep loading: a failed decode quarantines the user's whole config. */
class ConfigMigrationTest {
    /** Written by an earlier development build (extra VPN/isolation fields, no v0.6 categories). */
    private val legacy = """{"schema":1,"global":{"masterEnabled":true,"defaults":{"location":"ALLOW","clipboard":"ALLOW","identifiers":"ALLOW","sensors":"ALLOW","network":"ALLOW","contacts":"ALLOW","telephony":"ALLOW"},"auditLevel":"ACTIONS","redactSensitive":true,"retentionDays":14,"maxEvents":5000,"notifyRestricted":false},"policies":{"io.github.muntashirakon.AppManager":{"packageName":"io.github.muntashirakon.AppManager","enabled":true,"location":{"mode":"SIMULATE","latitude":0.0,"longitude":0.0,"systemDenial":false},"clipboard":{"mode":"DEFAULT"},"identifiers":{"androidId":"DEFAULT","deviceInfo":"DEFAULT","deviceProfile":"pixel_7","seed":"dab2ceb848475e2dd9a29f5bb0f24fa6"},"sensors":{"mode":"DEFAULT","restrictedGroups":["motion","compass"]},"network":{"mode":"DEFAULT"},"contacts":{"mode":"DEFAULT","restrictedSources":["contacts","call_log","calendar"],"systemDenial":false},"telephony":{"mode":"DEFAULT","carrierProfile":"tmobile_us","subscriptionCarriers":{}},"auditEnabled":true,"updatedAt":1796538401548,"startupChangedAt":1796538401548,"vpnVisibility":{"mode":"DEFAULT","clients":[]},"isolation":{"emptyProfile":true},"mediaSystemDenial":false}},"ui":{"theme":"SYSTEM","dynamicColor":true},"templates":[{"id":"17a706e5-b7a6-4960-b45f-933b131ed47b","name":"App Manager","location":"SIMULATE","clipboard":"DEFAULT","sensors":"DEFAULT","sensorGroups":["motion","compass"],"network":"DEFAULT","contacts":"DEFAULT","contactSources":["contacts","call_log","calendar"],"telephony":"DEFAULT","isolation":true,"vpn":"DEFAULT","auditEnabled":true,"builtIn":false,"latitude":0.0,"longitude":0.0,"locationSystemDenial":false,"androidId":"DEFAULT","deviceInfo":"DEFAULT","deviceProfile":"pixel_7","contactsSystemDenial":false,"carrierProfile":"tmobile_us","subscriptionCarriers":{},"vpnClients":[],"mediaSystemDenial":false}]}"""

    @Test
    fun legacyConfigDecodes() {
        val c = PolicySchema.json.decodeFromString(ConfigState.serializer(), legacy)
        assertEquals(setOf("io.github.muntashirakon.AppManager"), c.policies.keys)
        assertEquals(listOf("App Manager"), c.templates.map { it.name })
        assertEquals(Mode.SIMULATE, c.policies.values.first().location.mode)
    }

    @Test
    fun byteOrderMarkIsTolerated() {
        val bom = "﻿"
        val c = PolicySchema.json.decodeFromString(ConfigState.serializer(), PolicySchema.stripBom(bom + legacy))
        assertEquals(1, c.templates.size)
        val backup = BackupCodec.export(c, 1L, "test")
        assertTrue(BackupCodec.import(bom + backup) is ImportResult.Ok)
    }
}
