# Declarative REST Docs

Declarative REST Docs는 Kotlin으로 정의한 API 명세를 Spring MVC 테스트에서 MockMvc 요청과 Spring REST Docs 문서로 변환합니다.

## Gradle 설정

```kotlin
// settings.gradle.kts에서 LyghtKit 위치에 맞게 상대 경로를 바꿉니다.
includeBuild("../LyghtKit/libraries/rest-docs")
```

```kotlin
// build.gradle.kts에서 DeclarativeRestDocsTest를 사용할 때는 core를 포함하는 spring을 추가합니다.
dependencies {
  testImplementation("io.lyghtkit.restdocs:spring:0.0.1-SNAPSHOT")
}
```

```kotlin
// build.gradle.kts에서 Kotlin 문서 모델과 DSL만 사용할 때는 core를 추가합니다.
dependencies {
  implementation("io.lyghtkit.restdocs:core:0.0.1-SNAPSHOT")
}
```

## 요청 정의

`io.lyghtkit.restdocs` 패키지의 공개 타입을 사용합니다.
HTTP 메서드는 문자열로 전달하면 대문자로 변환됩니다.

생략할 수 있는 필드나 키에는 `optional = true`를 지정합니다.
`sample`에는 항상 정상 처리되는 대표 값을 넣습니다. `null`이 필요하면 별도 API 메서드나 엔드포인트를 사용합니다.

## 라이브러리 검증

```bash
# JDK 24를 준비하고 LyghtKit 루트에서 시작합니다.
cd libraries/rest-docs
./gradlew spotlessApply
./gradlew test
./gradlew build
```
