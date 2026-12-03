package com.holyvideo.app.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class CatalogListOrderTest {
    @Test
    fun newIdsStayInFrontAndAPartialRequestKeepsTheRest() {
        val rows = listOf(
            row("a", 0),
            row("b", 1),
            row("c", 2),
        )
        val fronted = CatalogListOrder.dense(rows, listOf("c", "b"))
        assertEquals(listOf("c", "b", "a"), fronted.map { it.id })
        assertEquals(listOf(0, 1, 2), fronted.map { it.listOrder })

        val arranged = CatalogListOrder.arrange(rows, listOf("c", "a"))
        assertEquals(listOf("b", "c", "a"), arranged.map { it.id })
        assertEquals(listOf(0, 1, 2), arranged.map { it.listOrder })
    }

    private fun row(id: String, order: Int) = CatalogEntity(
        id = id,
        name = id,
        sourceKind = "imported",
        fileName = "$id.json",
        storedPath = "/$id",
        importedAt = 1L,
        clipCount = 1,
        playableCount = 1,
        listOrder = order,
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CatalogOrderWriteTest {
    @Test
    fun reimportKeepsImportedAtAndReorderThenDeleteCompacts() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "catalog-order.db"
        context.deleteDatabase(name)
        val repo = LibraryRepository(context, SettingsStore(context), name)
        repo.start()
        repo.awaitReady()
        repo.import(listOf(file("alpha.json", "a1")))
        val alpha = repo.catalogs.first().single()
        repo.import(listOf(file("beta.json", "b1")))
        val afterBeta = repo.catalogs.first()
        assertEquals(listOf("beta", "alpha"), afterBeta.map { it.name })
        repo.import(listOf(file("alpha.json", "a2")))
        val afterRepeat = repo.catalogs.first()
        val repeated = afterRepeat.single { it.name == "alpha" }
        assertEquals(alpha.importedAt, repeated.importedAt)
        assertEquals(alpha.id, repeated.id)
        assertEquals(listOf("beta", "alpha"), afterRepeat.map { it.name })
        assertEquals(listOf(0, 1), afterRepeat.map { it.listOrder })

        repo.reorderCatalogs(listOf(repeated.id, afterRepeat.single { it.name == "beta" }.id))
        val flipped = repo.catalogs.first()
        assertEquals(listOf("alpha", "beta"), flipped.map { it.name })
        assertEquals(listOf(0, 1), flipped.map { it.listOrder })

        repo.deleteCatalog(flipped.single { it.name == "beta" }.id)
        val left = repo.catalogs.first()
        assertEquals(listOf("alpha"), left.map { it.name })
        assertEquals(0, left.single().listOrder)
    }

    private fun file(name: String, postId: String) = ImportFile(
        displayName = name,
        bytes = """{"posts":[{"id":"$postId","videos":[{"best_mp4_url":"https://cdn.example/$postId.mp4"}]}]}""".toByteArray(),
    )
}
