package com.erikraft.tool.plugin.store

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginStoreUrlTest {
    @Test
    fun githubMirrorUsesItsOwnFilesInsteadOfDeadUpstreamDownloadUrls() {
        assertEquals(
            "https://raw.githubusercontent.com/krishna3163/Dolphy-app-Plugins/main/plugins/example/example.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://raw.githubusercontent.com/krishna3163/Dolphy-app-Plugins/main/index.json",
                file = "plugins/example/example.dolphyplugin",
                declaredDownloadUrl = "https://raw.githubusercontent.com/unvoiddd/Dolphy-app-Plugins/HEAD/plugins/example/example.dolphyplugin",
            ),
        )
    }

    @Test
    fun rawGithubCatalogPreservesExplicitUrlsForOtherRepositories() {
        assertEquals(
            "https://raw.githubusercontent.com/vendor/custom-plugins/main/releases/example.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://raw.githubusercontent.com/krishna3163/Dolphy-app-Plugins/main/index.json",
                file = "plugins/example/example.dolphyplugin",
                declaredDownloadUrl = "https://raw.githubusercontent.com/vendor/custom-plugins/main/releases/example.dolphyplugin",
            ),
        )
    }

    @Test
    fun rawGithubCatalogPreservesExplicitUrlWhenFileIsMissing() {
        assertEquals(
            "https://cdn.example.com/plugins/standalone.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://raw.githubusercontent.com/krishna3163/Dolphy-app-Plugins/main/index.json",
                file = "",
                declaredDownloadUrl = "https://cdn.example.com/plugins/standalone.dolphyplugin",
            ),
        )
    }

    @Test
    fun rawGithubCatalogStillRejectsUnsafeRelativePaths() {
        assertEquals(
            "",
            resolveStoreDownloadUrl(
                indexUrl = "https://raw.githubusercontent.com/krishna3163/Dolphy-app-Plugins/main/index.json",
                file = "plugins/../../outside.dolphyplugin",
                declaredDownloadUrl = "https://example.invalid/outside.dolphyplugin",
            ),
        )
    }

    @Test
    fun nonGithubCatalogKeepsItsExplicitDownloadUrl() {
        assertEquals(
            "https://cdn.example.com/plugins/example.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://catalog.example.com/index.json",
                file = "plugins/example.dolphyplugin",
                declaredDownloadUrl = "https://cdn.example.com/plugins/example.dolphyplugin",
            ),
        )
    }

    @Test
    fun nonGithubCatalogPreservesPercentEncodedExplicitUrls() {
        assertEquals(
            "https://cdn.example.com/plugins/example%20plugin.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://catalog.example.com/index.json",
                file = "plugins/example%20plugin.dolphyplugin",
                declaredDownloadUrl = "https://cdn.example.com/plugins/example%20plugin.dolphyplugin",
            ),
        )
    }

    @Test
    fun missingDownloadUrlFallsBackToSafeRelativePath() {
        assertEquals(
            "https://catalog.example.com/plugins/example/example.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://catalog.example.com/index.json",
                file = "plugins/example/example.dolphyplugin",
                declaredDownloadUrl = "",
            ),
        )
    }

    @Test
    fun nonGithubCatalogFallsBackToPercentEncodedRelativePath() {
        assertEquals(
            "https://catalog.example.com/plugins/example%20plugin.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://catalog.example.com/index.json",
                file = "plugins/example%20plugin.dolphyplugin",
                declaredDownloadUrl = "",
            ),
        )
    }

    @Test
    fun nonGithubCatalogRejectsEncodedTraversalInRelativePaths() {
        assertEquals(
            "",
            resolveStoreDownloadUrl(
                indexUrl = "https://catalog.example.com/index.json",
                file = "plugins/%2e%2e/outside.dolphyplugin",
                declaredDownloadUrl = "",
            ),
        )
    }

    @Test
    fun catalogEntryWithoutFileIsKeptWhenItHasAnExplicitUrl() {
        assertEquals(
            "https://cdn.example.com/standalone/plugin.dolphyplugin",
            resolveStoreDownloadUrl(
                indexUrl = "https://catalog.example.com/index.json",
                file = "",
                declaredDownloadUrl = "https://cdn.example.com/standalone/plugin.dolphyplugin",
            ),
        )
    }
}
