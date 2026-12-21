package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrathPicksLearnedSortingTest {
    private val learnedPackages = mapOf(
        "ai" to listOf("com.google.android.apps.bard", "com.openai.chatgpt", "com.suno.android"),
        "audio" to listOf("com.audible.application", "com.discogs.app", "com.enya.enyamusic.national", "com.google.android.accessibility.soundamplifier", "com.google.android.apps.recorder", "com.google.android.apps.youtube.music", "com.sonos.acr2", "com.sony.songpal.mdr", "com.tmwrath.soundboost"),
        "bills" to listOf("com.brighthouse.mybhn", "com.geico.mobile", "com.mobilgov.nc", "com.rutherford.smartapps", "com.tmobile.tuesdays", "com.tsfrm.tsfpaycanteen"),
        "communication" to listOf("com.google.android.apps.googlevoice", "com.google.android.apps.messaging", "com.google.android.apps.tachyon", "com.google.android.contacts", "com.google.android.dialer", "com.google.android.gm", "org.telegram.messenger.web"),
        "financial" to listOf("com.affirm.central", "com.creditkarma.mobile", "com.google.android.apps.walletnfcrel", "com.myklarnamobile", "com.skylacu.skylacu", "com.squareup.cash", "org.ncsecu.mobile"),
        "food" to listOf("com.apptionlabs.meater_app", "com.dd.doordash"),
        "games" to listOf("com.activision.callofduty.shooter", "com.fun.lastwar.gp", "com.gamestar.perfectpiano", "com.valvesoftware.android.steam.community"),
        "health" to listOf("com.fitbit.FitbitMobile", "com.google.android.apps.safetyhub"),
        "home" to listOf("com.google.android.apps.chromecast.app", "com.philips.lighting.hue2", "io.homeassistant.companion.android"),
        "photography" to listOf("app.alextran.immich", "com.google.android.GoogleCamera", "com.google.android.apps.photos", "com.google.ar.lens", "com.handycloset.android.photolayers", "com.pcvirt.ImageEditor"),
        "productivity" to listOf("ch.protonmail.android", "com.collabora.libreoffice", "com.google.android.apps.docs", "com.google.android.apps.docs.editors.docs", "com.google.android.apps.labs.language.tailwind", "com.google.android.apps.magazines", "com.google.android.apps.pixel.aurelius", "com.microsoft.skydrive", "com.nextcloud.client", "com.pdfeditor.pdfeditorandriod", "it.niedermann.owncloud.notes", "md.obsidian", "org.ehub1100.eh.ui", "org.kde.kdeconnect_tp"),
        "shopping" to listOf("com.amazon.mShop.android.shopping", "com.chewy.android", "com.vistaauction.bidding"),
        "tm_wrath" to listOf("com.tmwrath.audiostudio", "com.tmwrath.edenaudio", "com.tmwrath.evokb", "com.tmwrath.ravenwriter"),
        "tools" to listOf("bbl.intl.bambulab.com", "com.android.chrome", "com.android.settings", "com.android.vending", "com.barkinglabs.fi", "com.github.catfriend1.syncthingandroid", "com.google.android.apps.adm", "com.google.android.apps.credentialmanager", "com.google.android.apps.kids.familylink", "com.google.android.apps.maps", "com.google.android.apps.nbu.files", "com.google.android.apps.pixel.agent", "com.google.android.apps.pixel.creativeassistant", "com.google.android.apps.tips", "com.google.android.apps.translate", "com.google.android.apps.wear.companion", "com.google.android.apps.wearables.maestro.companion", "com.google.android.apps.weather", "com.google.android.calculator", "com.google.android.calendar", "com.google.android.deskclock", "com.google.android.googlequicksearchbox", "com.google.android.keep", "com.mixplorer.silver", "com.natewren.darkflightfree", "com.server.auditor.ssh.client", "com.tailscale.ipn", "com.termux", "com.teslacoilsw.launcher", "com.theappninjas.fakegpsjoystick", "com.tmwrath.elysiumhome", "com.ubnt.easyunifi", "com.vison.macrochip.hiturbo.fpv", "com.x8bit.bitwarden", "io.github.forkmaintainers.iceraven", "org.torproject.torbrowser"),
        "video" to listOf("com.amazon.avod.thirdpartyclient", "com.cbs.app", "com.crunchyroll.crunchyroid", "com.deniscerri.ytdl", "com.google.android.videos", "com.google.android.youtube", "com.hidive.android", "com.hulu.plus", "com.netflix.mediaclient", "org.jellyfin.mobile", "org.videolan.vlc")
    )

    @Test
    fun learnedPhoneAssignmentsAreAuthoritativeAndDoNotCrossMatch() {
        val installed = learnedPackages.values.flatten().map { pkg ->
            InstalledAppRef(label = pkg.substringAfterLast('.'), packageName = pkg, componentKey = "$pkg/Main")
        }
        val presets = FolderAppPresets.resolveBundle(FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" })
        val owners = mutableMapOf<String, MutableList<String>>()
        presets.forEach { preset ->
            FolderAppPresets.resolveKeys(preset, installed).forEach { key ->
                owners.getOrPut(key.removePrefix("app:").substringBefore('/')) { mutableListOf() }.add(preset.id)
            }
        }
        learnedPackages.forEach { (expectedPreset, packages) ->
            packages.forEach { pkg -> assertEquals(pkg, listOf(expectedPreset), owners[pkg]) }
        }
    }

    @Test
    fun correctedNestedFolderStructureIsInTheBundle() {
        val byId = FolderAppPresets.ALL.associateBy { it.id }
        assertEquals("productivity", byId.getValue("ai").parentPresetId)
        assertEquals("health", byId.getValue("food").parentPresetId)
        assertTrue(FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" }.memberPresetIds.contains("food"))
    }

    @Test
    fun emptyEntertainmentParentIsRetainedWhenItsChildFoldersHaveApps() {
        val installed = listOf(
            InstalledAppRef(
                label = "YouTube",
                packageName = "com.google.android.youtube",
                componentKey = "com.google.android.youtube/Main"
            ),
            InstalledAppRef(
                label = "YouTube Music",
                packageName = "com.google.android.apps.youtube.music",
                componentKey = "com.google.android.apps.youtube.music/Main"
            ),
            InstalledAppRef(
                label = "Steam",
                packageName = "com.valvesoftware.android.steam.community",
                componentKey = "com.valvesoftware.android.steam.community/Main"
            )
        )
        val bundle = FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" }
        val resolved = FolderAppPresets.resolveBundleWithKeys(bundle, installed).associate { it.first.id to it.second }

        assertTrue(resolved.containsKey("entertainment"))
        assertTrue(resolved.getValue("entertainment").isEmpty())
        assertTrue(resolved.getValue("video").isNotEmpty())
        assertTrue(resolved.getValue("audio").isNotEmpty())
        assertTrue(resolved.getValue("games").isNotEmpty())
    }

    @Test
    fun wrathPicksRetainsTheCompleteStandardHierarchyWhenFoldersAreEmpty() {
        val bundle = FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" }
        val resolved = FolderAppPresets.resolveBundleWithKeys(bundle, emptyList())
        val resolvedIds = resolved.map { it.first.id }

        assertEquals(bundle.memberPresetIds, resolvedIds)
        assertTrue(resolved.all { it.second.isEmpty() })
        assertEquals("Gaming", resolved.first { it.first.id == "games" }.first.name)
        assertEquals("entertainment", resolved.first { it.first.id == "games" }.first.parentPresetId)
    }

    @Test
    fun unfamiliarAppsFollowWrathCategoryRulesAndReceiveOnlyOneOwner() {
        val installed = listOf(
            InstalledAppRef("Spotify Music", "com.spotify.music", "com.spotify.music/Main"),
            InstalledAppRef("Netflix Clone", "com.example.streaming", "com.example.streaming/Main"),
            InstalledAppRef("Citizens Bank", "com.citizens.mobile", "com.citizens.mobile/Main"),
            InstalledAppRef("Hue Smart Home", "com.vendor.iot", "com.vendor.iot/Main")
        )
        val bundle = FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" }
        val owners = mutableMapOf<String, MutableList<String>>()
        FolderAppPresets.resolveBundleWithKeys(bundle, installed).forEach { (preset, keys) ->
            keys.forEach { key ->
                val pkg = key.removePrefix("app:").substringBefore('/')
                owners.getOrPut(pkg) { mutableListOf() }.add(preset.id)
            }
        }

        assertEquals(listOf("audio"), owners["com.spotify.music"])
        assertEquals(listOf("video"), owners["com.example.streaming"])
        assertEquals(listOf("financial"), owners["com.citizens.mobile"])
        assertEquals(listOf("home"), owners["com.vendor.iot"])
    }

    @Test
    fun learnedPackagesAreStoredAsPackageLevelExamples() {
        val byId = FolderAppPresets.ALL.associateBy { it.id }
        learnedPackages.forEach { (presetId, packages) ->
            assertEquals(packages.toSet(), byId.getValue(presetId).exactPackages.toSet())
        }
    }
}
