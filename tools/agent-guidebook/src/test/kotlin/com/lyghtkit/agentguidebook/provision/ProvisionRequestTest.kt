package com.lyghtkit.agentguidebook.provision

import io.kotest.core.spec.style.FeatureSpec
import java.nio.file.Path
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

class ProvisionRequestTest :
    FeatureSpec({
      feature("Provision 요청 입력") {
        scenario("요청 생성 뒤 원본 파일 경로 목록을 바꾸면, 요청 목록은 유지됩니다.") {
          val suppliedFilepaths = mutableListOf(Path.of("/workspace/project/src/Order.kt"))
          val request =
              ProvisionRequest(
                  sessionId = SessionId("codex-session"),
                  cwd = Path.of("/workspace/project"),
                  filepaths = suppliedFilepaths,
              )

          suppliedFilepaths.clear()
          suppliedFilepaths.add(Path.of("/workspace/project/src/Other.kt"))

          assertThat(request.filepaths).containsExactly(Path.of("/workspace/project/src/Order.kt"))
        }

        scenario("요청의 파일 경로 목록을 외부에서 수정하면, 수정이 거부됩니다.") {
          val filepath = Path.of("/workspace/project/src/Order.kt")
          val request =
              ProvisionRequest(
                  sessionId = SessionId("codex-session"),
                  cwd = Path.of("/workspace/project"),
                  filepaths = listOf(filepath),
              )

          assertThatThrownBy {
                (request.filepaths as MutableList<Path>).add(
                    Path.of("/workspace/project/src/Other.kt")
                )
              }
              .isInstanceOf(UnsupportedOperationException::class.java)

          assertThat(request.filepaths).containsExactly(filepath)
        }
      }
    })
