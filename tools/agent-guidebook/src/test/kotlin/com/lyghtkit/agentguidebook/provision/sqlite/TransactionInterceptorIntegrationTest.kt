package com.lyghtkit.agentguidebook.provision.sqlite

import com.lyghtkit.agentguidebook.domain.GuidelineId
import com.lyghtkit.agentguidebook.provision.Provision
import com.lyghtkit.agentguidebook.provision.SessionId
import com.lyghtkit.agentguidebook.provision.transactionProbe
import io.kotest.core.spec.style.FeatureSpec
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException
import java.time.Instant
import java.util.Comparator
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

class TransactionInterceptorIntegrationTest :
    FeatureSpec({
      feature("Exposed가 관리하는 SQLite 트랜잭션") {
        scenario("어노테이션이 없는 함수는 DB를 열기 전에 거부합니다.") {
          withTemporaryDirectory { directory ->
            val config = SqliteConfig(directory.resolve("history.sqlite"))
            assertThatThrownBy { TransactionInterceptor(config).bind(::provision) }
                .isInstanceOf(IllegalArgumentException::class.java)
            assertThat(config.databasePath).doesNotExist()
          }
        }

        scenario("활성 트랜잭션에서는 별도의 트랜잭션을 시작할 수 없습니다.") {
          withTemporaryDirectory { directory ->
            val config = SqliteConfig(directory.resolve("history.sqlite"))
            val transact = TransactionInterceptor(config).bind(::transactionProbe)
            transact {
              assertThatThrownBy { transact { throw AssertionError("중첩 실행") } }
                  .isInstanceOf(IllegalStateException::class.java)
            }
          }
        }

        scenario("새 스키마 준비 뒤 조회와 기록은 callback에서 원자적으로 동작합니다.") {
          withTemporaryDirectory { directory ->
            val databasePath = directory.resolve("nested/history.sqlite")
            val transact =
                TransactionInterceptor(SqliteConfig(databasePath)).bind(::transactionProbe)
            val repository = SqliteRepository()
            val sessionId = SessionId("session-a")
            val written = provision("fresh-schema-rule")

            assertThatThrownBy {
                  transact {
                    assertThat(repository.provisions(sessionId)).isEmpty()
                    repository.record(listOf(written))
                    assertThat(repository.provisions(sessionId).map { it.guidelineId.value })
                        .containsExactly("fresh-schema-rule")
                    error("callback을 실패시켜 기록을 rollback합니다.")
                  }
                }
                .isInstanceOf(IllegalStateException::class.java)

            assertThat(databasePath).exists()
            assertThat(provisionCount(databasePath)).isZero()
            assertThat(provisionColumns(databasePath))
                .containsExactly("session_id", "guideline_id", "provided_at")
          }
        }

        scenario("callback SQL 실패는 다시 실행하지 않고 앞선 기록을 rollback합니다.") {
          withTemporaryDirectory { directory ->
            val databasePath = directory.resolve("history.sqlite")
            val transact =
                TransactionInterceptor(SqliteConfig(databasePath)).bind(::transactionProbe)
            val repository = SqliteRepository()
            var callbackAttempts = 0

            assertThatThrownBy {
                  transact {
                    callbackAttempts += 1
                    repository.record(listOf(provision("before-sql-failure")))
                    throw SQLException("callback SQL 오류", "SQLITE_CONSTRAINT", 19)
                  }
                }
                .isInstanceOf(SQLException::class.java)

            assertThat(callbackAttempts).isEqualTo(1)
            assertThat(provisionCount(databasePath)).isZero()
          }
        }
      }
    })

private fun provision(guidelineId: String): Provision =
    Provision(
        sessionId = SessionId("session-a"),
        guidelineId = GuidelineId(guidelineId),
        providedAt = Instant.parse("2026-10-18T12:00:00Z"),
    )

private fun provisionCount(databasePath: Path): Int =
    DriverManager.getConnection("jdbc:sqlite:$databasePath").use { connection ->
      connection.createStatement().use { statement ->
        statement.executeQuery("SELECT COUNT(*) FROM provision").use { resultSet ->
          assertThat(resultSet.next()).isTrue()
          resultSet.getInt(1)
        }
      }
    }

private fun provisionColumns(databasePath: Path): List<String> {
  val columns = ArrayList<String>()
  DriverManager.getConnection("jdbc:sqlite:$databasePath").use { connection ->
    connection.createStatement().use { statement ->
      statement.executeQuery("PRAGMA table_info(provision)").use { resultSet ->
        while (resultSet.next()) {
          columns.add(resultSet.getString("name"))
        }
      }
    }
  }
  return columns
}

private fun withTemporaryDirectory(action: (Path) -> Unit) {
  val directory = Files.createTempDirectory("guidebook-unit-of-work-")
  try {
    action(directory)
  } finally {
    Files.walk(directory).use { paths ->
      paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
    }
  }
}
