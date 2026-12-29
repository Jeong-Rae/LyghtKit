package com.lyghtkit.agentguidebook.search

import io.kotest.core.spec.style.FeatureSpec
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

class RecallContractTest :
    FeatureSpec({
      val sources = Path.of("src/test/resources/recall/sources")
      val path = "MasterServer/SignIn.java"
      val contract = RecallExpectation("test", setOf(path), emptySet())
      val ids = setOf("test")
      feature("Recall 계약 검사") {
        scenario("등록한 파일만 판정한다") {
          assertThat(contract.cases(sources, ids)).isEqualTo(mapOf(sources.resolve(path) to true))
        }
        scenario("없는 지침을 거부한다") {
          assertThatThrownBy { contract.cases(sources, emptySet()) }
              .isInstanceOf(IllegalArgumentException::class.java)
              .hasMessageContaining("test")
        }
        scenario("금지 목록의 파일도 존재해야 한다") {
          assertThatThrownBy {
                contract.copy(mustNotMatch = setOf("missing.java")).cases(sources, ids)
              }
              .isInstanceOf(IllegalArgumentException::class.java)
              .hasMessageContaining("missing.java")
        }
        scenario("같은 파일에 상충하는 기대를 허용하지 않는다") {
          assertThatThrownBy { contract.copy(mustNotMatch = setOf(path)).cases(sources, ids) }
              .isInstanceOf(IllegalArgumentException::class.java)
              .hasMessageContaining(path)
        }
        scenario("잘못된 JSON의 경로를 알린다") {
          val file = Files.createTempFile("recall", ".json")
          try {
            file.writeText("{")
            assertThatThrownBy { readExpectation(file) }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining(file.toString())
          } finally {
            Files.deleteIfExists(file)
          }
        }
      }
    })
