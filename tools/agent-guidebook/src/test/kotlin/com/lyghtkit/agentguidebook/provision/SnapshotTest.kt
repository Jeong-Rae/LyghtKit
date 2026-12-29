package com.lyghtkit.agentguidebook.provision

import com.lyghtkit.agentguidebook.provision.sqlite.SqliteConfig
import com.lyghtkit.agentguidebook.snapshot.*
import io.kotest.core.spec.style.FeatureSpec
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.sql.DriverManager
import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

class SnapshotTest :
    FeatureSpec({
      feature("실제 검색의 증거와 제공 결과") {
        scenario("원본 삭제 뒤에도 최초 일치, 캐시 재사용, 세션별 제공을 구분한다") {
          withProvisionProject { p ->
            writeGuideline(p.cwd, "rule/guideline.yaml", "test-rule", "OrderService")
            val config = SqliteConfig(p.cwd.resolve("state/history.sqlite"))
            val service = Factory.fileSystem(config)
            val request = ProvisionRequest(SessionId("first"), p.cwd, listOf(p.sourceFile))
            fun approve() {
              val plan = approval(p.cwd, listOf("src/OrderService.kt"))
              Files.createDirectories(config.databasePath.parent)
              Files.setPosixFilePermissions(
                  config.databasePath.parent,
                  PosixFilePermissions.fromString("rwx------"),
              )
              val file =
                  Files.writeString(
                      config.databasePath.resolveSibling("snapshot-approval.json"),
                      Json.encodeToString(plan),
                  )
              Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
            }
            val original = "/*😀*/ class OrderService { val x = OrderService() }"
            Files.writeString(p.sourceFile, original)
            approve()
            assertThat(service(request)).hasSize(1)
            assertThat(service(request)).isEmpty()
            Files.writeString(p.sourceFile, original + "\n")
            approve()
            assertThat(service(request)).isEmpty()
            assertThat(service(ProvisionRequest(SessionId("second"), p.cwd, listOf(p.sourceFile))))
                .hasSize(1)
            Files.writeString(p.sourceFile, "class OrderService // unapproved")
            assertThat(service(ProvisionRequest(SessionId("third"), p.cwd, listOf(p.sourceFile))))
                .hasSize(1)
            Files.writeString(p.sourceFile, "class OrderService // api_key=example")
            assertThat(approval(p.cwd, listOf("src/OrderService.kt")).cases).isEmpty()
            Files.delete(p.sourceFile)
            Files.delete(p.cwd.resolve(".agents/guides/rule/content.md"))
            Files.delete(p.cwd.resolve(".agents/guides/rule/guideline.yaml"))
            DriverManager.getConnection("jdbc:sqlite:${config.databasePath}").use { db ->
              db.createStatement().use { s ->
                s.executeQuery("SELECT * FROM guide_snapshot").use { rows ->
                  val stored = mutableSetOf<String>()
                  while (rows.next()) {
                    val payload = rows.getString("payload")
                    assertThat(digest(payload)).isEqualTo(rows.getString("snapshot_id"))
                    val snapshot = Json.decodeFromString<Snapshot>(payload)
                    stored.add(snapshot.source)
                    assertThat(snapshot.source.substring(snapshot.start, snapshot.endExclusive))
                        .isEqualTo("OrderService")
                    assertThat(snapshot.start).isEqualTo(snapshot.source.indexOf("OrderService"))
                    assertThat(snapshot.rule.pattern).isEqualTo("OrderService")
                    assertThat(snapshot.repository).isEqualTo("acme/backend-order")
                    assertThat(snapshot.rule.content.trim()).isEqualTo("서비스 규칙입니다.")
                  }
                  assertThat(stored).containsExactlyInAnyOrder(original, original + "\n")
                }
                s.executeQuery("SELECT * FROM guide_observation ORDER BY sequence").use { rows ->
                  val events = mutableListOf<Pair<Boolean, Boolean>>()
                  while (rows.next()) events.add(
                      rows.getBoolean("matched") to rows.getBoolean("provided")
                  )
                  assertThat(events)
                      .containsExactly(true to true, false to false, true to false, true to true)
                }
              }
            }
          }
        }
        scenario("관측 저장 실패 후 같은 파일을 다시 처리할 수 있다") {
          withProvisionProject { p ->
            writeGuideline(p.cwd, "rule/guideline.yaml", "test-rule", "OrderService")
            val config = SqliteConfig(p.cwd.resolve("history.sqlite"))
            Files.setPosixFilePermissions(p.cwd, PosixFilePermissions.fromString("rwx------"))
            val policy =
                Files.writeString(
                    p.cwd.resolve("snapshot-approval.json"),
                    Json.encodeToString(approval(p.cwd, listOf("src/OrderService.kt"))),
                )
            Files.setPosixFilePermissions(policy, PosixFilePermissions.fromString("rw-------"))
            val service = Factory.fileSystem(config)
            fun request(id: String) = ProvisionRequest(SessionId(id), p.cwd, listOf(p.sourceFile))
            service(request("init"))
            fun sql(statement: String) =
                DriverManager.getConnection("jdbc:sqlite:${config.databasePath}").use { db ->
                  db.createStatement().use { it.execute(statement) }
                }
            sql(
                "CREATE TRIGGER stop_event BEFORE INSERT ON guide_observation BEGIN SELECT RAISE(ABORT,'fail'); END"
            )
            assertThatThrownBy { service(request("retry")) }.isInstanceOf(Exception::class.java)
            sql("DROP TRIGGER stop_event")
            assertThat(service(request("retry"))).hasSize(1)
          }
        }
      }
    })
