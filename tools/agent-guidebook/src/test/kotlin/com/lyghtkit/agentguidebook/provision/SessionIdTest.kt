package com.lyghtkit.agentguidebook.provision

import io.kotest.core.spec.style.FeatureSpec
import io.kotest.datatest.withScenarios
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

class SessionIdTest :
    FeatureSpec({
      feature("Session 식별자") {
        withScenarios(
            nameFn = { it.name },
            listOf(
                InvalidSessionIdScenario(
                    name = "Session 식별자가 빈 문자열이면, 생성이 거부됩니다.",
                    value = "",
                ),
                InvalidSessionIdScenario(
                    name = "Session 식별자가 공백으로만 구성되면, 생성이 거부됩니다.",
                    value = " \n\t ",
                ),
            ),
        ) { scenario ->
          assertThatThrownBy { SessionId(scenario.value) }
              .isInstanceOf(IllegalArgumentException::class.java)
        }

        scenario("Session 식별자에 앞뒤 공백이 있어도, 원본 문자열을 보존합니다.") {
          val value = " codex-session-123 "

          val sessionId = SessionId(value)

          assertThat(sessionId.value).isEqualTo(value)
        }
      }
    })

private data class InvalidSessionIdScenario(
    val name: String,
    val value: String,
)
