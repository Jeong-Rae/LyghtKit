package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.domain.GuidelineId
import com.lyghtkit.agentguidebook.domain.MatchedGuideline
import io.kotest.core.spec.style.FeatureSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.assertj.core.api.Assertions.assertThat

class PostToolUseOutputAdapterTest :
    FeatureSpec({
      val adapter = PostToolUseOutputAdapter()

      feature("Codex PostToolUse 지침 응답") {
        scenario("여러 지침을 렌더링하면, 검색 순서와 Context 형식을 유지합니다.") {
          val guidelines =
              listOf(
                  MatchedGuideline(
                      id = GuidelineId("first-rule"),
                      content = "첫 번째 지침 본문입니다.",
                  ),
                  MatchedGuideline(
                      id = GuidelineId("second-rule"),
                      content = "두 번째 지침 본문입니다.",
                  ),
              )

          val response = checkNotNull(adapter.render(guidelines))
          val root = Json.parseToJsonElement(response).jsonObject
          val hookSpecificOutput = root.getValue("hookSpecificOutput").jsonObject

          assertThat(root.keys).containsExactlyInAnyOrder("hookSpecificOutput")
          assertThat(hookSpecificOutput.keys)
              .containsExactlyInAnyOrder("hookEventName", "additionalContext")
          assertThat(hookSpecificOutput.getValue("hookEventName").jsonPrimitive.content)
              .isEqualTo("PostToolUse")
          assertThat(hookSpecificOutput.getValue("additionalContext").jsonPrimitive.content)
              .isEqualTo("[first-rule]\n첫 번째 지침 본문입니다.\n\n[second-rule]\n두 번째 지침 본문입니다.")
        }

        scenario("지침 목록이 비어 있으면, 응답을 만들지 않습니다.") {
          assertThat(adapter.render(emptyList())).isNull()
        }

        scenario("Context에 한글과 따옴표, 역슬래시, 줄바꿈이 있으면, JSON roundtrip 뒤 원문을 보존합니다.") {
          val content = "한글 \"따옴표\", 역슬래시 \\와 줄바꿈\n다음 줄입니다."
          val guideline =
              MatchedGuideline(
                  id = GuidelineId("special-rule"),
                  content = content,
              )

          val response = checkNotNull(adapter.render(listOf(guideline)))
          val root = Json.parseToJsonElement(response).jsonObject
          val hookSpecificOutput = root.getValue("hookSpecificOutput").jsonObject
          val additionalContext =
              hookSpecificOutput.getValue("additionalContext").jsonPrimitive.content

          assertThat(additionalContext).isEqualTo("[special-rule]\n$content")
        }
      }
    })
