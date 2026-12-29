# Spring Initialize

Spring Initialize는 네트워크 연결 없이 Kotlin 기반 Spring 프로젝트를 만듭니다.
Bash 4 이상에서 LyghtKit 저장소 루트를 기준으로 실행합니다.

## 프로젝트 생성

프로젝트 이름은 영문 소문자로 시작하고 영문 소문자와 숫자, 하이픈만 사용합니다.
그룹은 점으로 구분한 소문자 패키지 이름입니다.
출력 경로는 상위 디렉터리만 존재해야 합니다.

```bash
# 단일 모듈의 프로젝트 이름과 그룹을 바꿉니다.
# 출력 경로를 생략하면 현재 디렉터리 아래에 프로젝트 이름으로 폴더를 만듭니다.
./lyghtkit initialize single hello-app io.example
```

```bash
# 여러 모듈을 만들 때는 프로젝트 이름과 그룹, 출력 경로를 바꿉니다.
# ../orders에 presentation과 application, domain, infrastructure, batch, worker를 만듭니다.
./lyghtkit initialize multi order-service io.example ../orders
```

## 빌드

```bash
# JDK 24를 준비하고 생성한 프로젝트 디렉터리에서 실행합니다.
./gradlew spotlessApply
./gradlew test
./gradlew build
```

API 문서가 필요하면 [Declarative REST Docs](../../libraries/rest-docs/README.md)를 연결합니다.
