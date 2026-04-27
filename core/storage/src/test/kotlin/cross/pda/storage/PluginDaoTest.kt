package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class PluginDaoTest : StringSpec({

    "listAll returns empty when t_plugin has no rows" {
        Database.inMemory().use { db ->
            PluginDao(db).listAll().isEmpty() shouldBe true
        }
    }

    "listAll returns rows ordered by id ascending" {
        Database.inMemory().use { db ->
            db.connection.prepareStatement(
                "INSERT INTO t_plugin (id, name, ver, author, mail) VALUES (?, ?, ?, ?, ?)",
            ).use { ps ->
                listOf(
                    Triple(2, "AllInPayPlugin", "1.0"),
                    Triple(1, "ProxyToSSL", "0.9"),
                    Triple(3, "PayExpress", "2.1"),
                ).forEach { (id, name, ver) ->
                    ps.setInt(1, id)
                    ps.setString(2, name)
                    ps.setString(3, ver)
                    ps.setString(4, "PAX")
                    ps.setString(5, "dev@pax.com")
                    ps.executeUpdate()
                }
            }
            val rows = PluginDao(db).listAll()
            rows.map { it.id } shouldBe listOf(1, 2, 3)
            rows.map { it.name } shouldBe listOf("ProxyToSSL", "AllInPayPlugin", "PayExpress")
        }
    }

    "listAll tolerates NULL author / mail (returned as empty strings)" {
        Database.inMemory().use { db ->
            db.connection.prepareStatement(
                "INSERT INTO t_plugin (id, name, ver, author, mail) VALUES (1, 'X', '1.0', NULL, NULL)",
            ).use { it.executeUpdate() }
            val row = PluginDao(db).listAll().single()
            row.author shouldBe ""
            row.email shouldBe ""
        }
    }
})
