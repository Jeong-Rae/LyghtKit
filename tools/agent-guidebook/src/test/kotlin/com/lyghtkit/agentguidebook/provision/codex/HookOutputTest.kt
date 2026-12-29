package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.domain.GuidelineId
import com.lyghtkit.agentguidebook.domain.MatchedGuideline
import io.kotest.core.spec.style.FeatureSpec
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets.UTF_8
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

class HookOutputTest :
    FeatureSpec({
      feature("Codex Hook 출력 포트") {
        scenario("정상 응답을 UTF-8 바이트 그대로 stdout에 쓰고 flush하며 스트림을 닫지 않습니다.") {
          val stdout = PortTrackingOutputStream()
          val stderr = PortTrackingOutputStream()
          val guidelines = listOf(MatchedGuideline(GuidelineId("style-rule"), "스타일 지침입니다."))
          val expected =
              checkNotNull(PostToolUseOutputAdapter().render(guidelines)).toByteArray(UTF_8)

          HookOutput(stdout, stderr, PostToolUseOutputAdapter()).present(guidelines)

          assertThat(stdout.bytes).isEqualTo(expected)
          assertThat(stdout.flushCount).isEqualTo(1)
          assertThat(stdout.flushSnapshots).singleElement().isEqualTo(expected)
          assertThat(stderr.writeCount).isZero()
          assertThat(stderr.flushCount).isZero()
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
        }

        scenario("렌더링 결과가 null이면 두 스트림에 쓰거나 flush하지 않고 닫지 않습니다.") {
          val stdout = PortTrackingOutputStream()
          val stderr = PortTrackingOutputStream()

          HookOutput(stdout, stderr, PostToolUseOutputAdapter()).present(emptyList())

          assertThat(stdout.writeCount).isZero()
          assertThat(stdout.flushCount).isZero()
          assertThat(stderr.writeCount).isZero()
          assertThat(stderr.flushCount).isZero()
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
        }

        scenario("stdout 쓰기 IOException이 전파되고 stderr로 우회하지 않습니다.") {
          val failure = IOException("stdout 쓰기 실패")
          val stdout = PortFailingWriteOutputStream(failure)
          val stderr = PortTrackingOutputStream()

          assertThatThrownBy {
                HookOutput(stdout, stderr, PostToolUseOutputAdapter()).present(sampleGuidelines)
              }
              .isInstanceOf(IOException::class.java)
          assertThat(stderr.writeCount).isZero()
          assertThat(stderr.flushCount).isZero()
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
        }

        scenario("stdout flush IOException이 전파되고 stderr로 우회하지 않습니다.") {
          val failure = IOException("stdout flush 실패")
          val stdout = PortFailingFlushOutputStream(failure)
          val stderr = PortTrackingOutputStream()
          val expected =
              checkNotNull(PostToolUseOutputAdapter().render(sampleGuidelines)).toByteArray(UTF_8)

          assertThatThrownBy {
                HookOutput(stdout, stderr, PostToolUseOutputAdapter()).present(sampleGuidelines)
              }
              .isInstanceOf(IOException::class.java)
          assertThat(stdout.bytes).isEqualTo(expected)
          assertThat(stdout.flushSnapshots).singleElement().isEqualTo(expected)
          assertThat(stderr.writeCount).isZero()
          assertThat(stderr.flushCount).isZero()
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
        }

        scenario("diagnose는 UTF-8 메시지와 한 줄바꿈을 stderr에만 쓰고 flush합니다.") {
          val stdout = PortTrackingOutputStream()
          val stderr = PortTrackingOutputStream()
          val message = "저장소 연결 실패"
          val expected = (message + "\n").toByteArray(UTF_8)

          HookOutput(stdout, stderr, PostToolUseOutputAdapter()).diagnose(message)

          assertThat(stderr.bytes).isEqualTo(expected)
          assertThat(stderr.flushCount).isEqualTo(1)
          assertThat(stderr.flushSnapshots).singleElement().isEqualTo(expected)
          assertThat(stdout.writeCount).isZero()
          assertThat(stdout.flushCount).isZero()
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
        }

        scenario("stderr 쓰기 IOException은 내부 처리하고 Error는 전파하며 stdout을 건드리지 않습니다.") {
          val writeFailure = IOException("stderr 쓰기 실패")
          val stdout = PortTrackingOutputStream()
          val stderr = PortFailingWriteOutputStream(writeFailure)

          HookOutput(stdout, stderr, PostToolUseOutputAdapter()).diagnose("진단")

          assertThat(stderr.writeCount).isPositive()
          assertThat(stderr.flushCount).isZero()
          assertThat(stdout.writeCount).isZero()
          assertThat(stdout.flushCount).isZero()

          val error = AssertionError("stderr Error")
          val errorOutput = PortFailingWriteErrorOutputStream(error)
          assertThatThrownBy {
                HookOutput(stdout, errorOutput, PostToolUseOutputAdapter()).diagnose("진단")
              }
              .isSameAs(error)
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
          assertThat(errorOutput.closed).isFalse()
        }

        scenario("stderr flush IOException은 내부 처리하고 stdout으로 우회하지 않으며 스트림을 닫지 않습니다.") {
          val stdout = PortTrackingOutputStream()
          val stderr = PortFailingFlushOutputStream(IOException("stderr flush 실패"))
          val message = "진단 실패"
          val expected = (message + "\n").toByteArray(UTF_8)

          HookOutput(stdout, stderr, PostToolUseOutputAdapter()).diagnose(message)

          assertThat(stderr.bytes).isEqualTo(expected)
          assertThat(stderr.flushCount).isEqualTo(1)
          assertThat(stderr.flushSnapshots).singleElement().isEqualTo(expected)
          assertThat(stdout.writeCount).isZero()
          assertThat(stdout.flushCount).isZero()
          assertThat(stdout.closed).isFalse()
          assertThat(stderr.closed).isFalse()
        }
      }
    })

private open class PortTrackingOutputStream : OutputStream() {
  private val output = ByteArrayOutputStream()
  var writeCount = 0
    private set

  var flushCount = 0
    private set

  private val capturedFlushes = mutableListOf<ByteArray>()
  val flushSnapshots: List<ByteArray>
    get() = capturedFlushes.toList()

  var closed = false
    private set

  val bytes: ByteArray
    get() = output.toByteArray()

  override fun write(value: Int) {
    writeCount += 1
    output.write(value)
  }

  override fun write(
      bytes: ByteArray,
      offset: Int,
      length: Int,
  ) {
    writeCount += 1
    output.write(bytes, offset, length)
  }

  override fun flush() {
    flushCount += 1
    capturedFlushes += output.toByteArray()
  }

  override fun close() {
    closed = true
  }
}

private class PortFailingWriteOutputStream(private val failure: IOException) : OutputStream() {
  var writeCount = 0
    private set

  var flushCount = 0
    private set

  var closed = false
    private set

  override fun write(value: Int) {
    writeCount += 1
    throw failure
  }

  override fun write(
      bytes: ByteArray,
      offset: Int,
      length: Int,
  ) {
    writeCount += 1
    throw failure
  }

  override fun flush() {
    flushCount += 1
  }

  override fun close() {
    closed = true
  }
}

private class PortFailingFlushOutputStream(private val failure: IOException) :
    PortTrackingOutputStream() {
  override fun flush() {
    super.flush()
    throw failure
  }
}

private class PortFailingWriteErrorOutputStream(private val failure: AssertionError) :
    OutputStream() {
  var closed = false
    private set

  override fun write(value: Int) {
    throw failure
  }

  override fun close() {
    closed = true
  }
}

private val sampleGuidelines = listOf(MatchedGuideline(GuidelineId("style-rule"), "스타일 지침입니다."))
