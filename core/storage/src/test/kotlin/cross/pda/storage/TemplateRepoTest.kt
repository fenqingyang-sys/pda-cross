package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class TemplateRepoTest : StringSpec({

    fun newRepo(db: Database): TemplateRepo =
        TemplateRepo(TemplateFuncDao(db), TemplateParamDao(db))

    "loadAll returns empty snapshot for an unknown paramid" {
        Database.inMemory().use { db ->
            val repo = newRepo(db)
            val snap = repo.loadAll(paramid = 5)
            snap.paramid shouldBe 5
            snap.funcs shouldBe emptyList()
        }
    }

    "save then loadAll round-trips a multi-func snapshot" {
        Database.inMemory().use { db ->
            val repo = newRepo(db)
            val snap = TemplateSnapshot(
                paramid = 5,
                funcs = listOf(
                    TemplateFuncEntry(
                        funcCode = "PROXY_LEFT_PORT",
                        params = listOf(
                            NameValue("host", "127.0.0.1"),
                            NameValue("port", "8000"),
                        ),
                    ),
                    TemplateFuncEntry(
                        funcCode = "ARQC",
                        params = listOf(NameValue("key", null)),
                    ),
                ),
            )
            repo.save(snap)

            val loaded = repo.loadAll(5)
            loaded.paramid shouldBe 5
            loaded.funcs shouldHaveSize 2
            loaded.funcs.map { it.funcCode } shouldBe listOf("PROXY_LEFT_PORT", "ARQC")
            loaded.funcs[0].params shouldBe listOf(
                NameValue("host", "127.0.0.1"),
                NameValue("port", "8000"),
            )
            loaded.funcs[1].params shouldBe listOf(NameValue("key", null))
        }
    }

    "save deletes prior rows for the same paramid before inserting (no duplication)" {
        Database.inMemory().use { db ->
            val repo = newRepo(db)
            repo.save(
                TemplateSnapshot(
                    paramid = 5,
                    funcs = listOf(
                        TemplateFuncEntry("OLD", listOf(NameValue("k", "v"))),
                    ),
                )
            )
            repo.save(
                TemplateSnapshot(
                    paramid = 5,
                    funcs = listOf(
                        TemplateFuncEntry("NEW", listOf(NameValue("k2", "v2"))),
                    ),
                )
            )
            val loaded = repo.loadAll(5)
            loaded.funcs shouldHaveSize 1
            loaded.funcs[0].funcCode shouldBe "NEW"
        }
    }

    "save isolates one paramid from another" {
        Database.inMemory().use { db ->
            val repo = newRepo(db)
            repo.save(TemplateSnapshot(1, listOf(TemplateFuncEntry("A", listOf(NameValue("k", "v"))))))
            repo.save(TemplateSnapshot(2, listOf(TemplateFuncEntry("B", listOf(NameValue("k", "v"))))))
            repo.loadAll(1).funcs.single().funcCode shouldBe "A"
            repo.loadAll(2).funcs.single().funcCode shouldBe "B"
        }
    }

    "deleteAll wipes only that paramid's funcs and params" {
        Database.inMemory().use { db ->
            val repo = newRepo(db)
            repo.save(TemplateSnapshot(1, listOf(TemplateFuncEntry("A", listOf(NameValue("k", "v"))))))
            repo.save(TemplateSnapshot(2, listOf(TemplateFuncEntry("B", listOf(NameValue("k", "v"))))))
            repo.deleteAll(1)
            repo.loadAll(1).funcs shouldBe emptyList()
            repo.loadAll(2).funcs shouldHaveSize 1
        }
    }
})
