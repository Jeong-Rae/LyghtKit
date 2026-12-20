# 유스케이스 중심의 헥사고날 아키텍처와 DDD

모듈러 모놀리스는 하나의 애플리케이션으로 배포하면서 업무 모듈의 경계를 코드로 유지합니다. DDD(Domain-Driven Design)로 업무 규칙과 모듈의 경계를 정하고, 헥사고날 아키텍처로 각 모듈의 유스케이스를 웹/저장소/외부 시스템과 연결합니다.

## 1. 모듈과 패키지 구조

같은 용어와 업무 규칙이 적용되는 범위를 바운디드 컨텍스트(BC)라고 부릅니다. 각 업무 모듈은 하나의 컨텍스트를 담당합니다. 아래는 구성 예시입니다.

```text
post/
├── domain/
├── application/
│   ├── writing/
│   ├── detail/
│   └── port/
│       ├── in/
│       └── out/
└── adapter/
    ├── in/
    │   └── web/
    └── out/
        └── persistence/
```

| 패키지 | 책임 | 게시글 예시 |
| --- | --- | --- |
| `domain` | 업무 개념과 규칙을 표현하는 애그리거트/엔티티/값 객체 | `Post`, `PostId` |
| `application.writing` | 입력 포트를 구현하고 도메인 연산과 외부 호출의 순서 및 트랜잭션 범위를 제어 | `WritePostUseCase` |
| `application.detail` | 게시글 상세 조회의 접근 조건과 조회 호출을 조율 | `GetPostDetailUseCase` |
| `application.port.in` | 호출자가 수행할 수 있는 작업과 입출력 타입을 정의 | `WritePost`, `WritePostResult`, `GetPostDetail`, `PostDetailResult` |
| `application.port.out` | 유스케이스가 필요로 하는 저장/조회/외부 연동을 내부 타입으로 정의 | `PostRepository`, `PostQueryPort` |
| `adapter.in.web` | HTTP 요청을 입력 포트 호출로 연결하고 작업 결과를 HTTP 응답으로 변환 | `PostController`, `WritePostRequest`, `WritePostResponse`, `PostDetailResponse` |
| `adapter.out.persistence` | 저장소/조회 포트를 구현하고 데이터를 도메인 모델이나 조회 모델로 변환 | `PostRepositoryAdapter`, `PostPersistenceMapper`, `PostEntity`, `PostQueryAdapter` |

### 모듈 안에서 코드를 나누는 기준

- **도메인** — 한 번의 변경에서 함께 지켜야 하는 규칙을 애그리거트에 모읍니다. 게시글 제목과 본문이 비어 있지 않아야 한다는 생성 규칙은 `Post.write()`에서 적용합니다. 여러 도메인 객체에 걸친 업무 규칙에 자연스러운 소유자가 없으면 도메인 서비스를 둡니다.
- **유스케이스/서비스** — 작업의 공개 진입점은 유스케이스에 둡니다. 처리 순서와 트랜잭션 범위를 그 진입점에서 읽을 수 있게 구성합니다. 여러 유스케이스가 실제로 공유하는 조율 로직은 담당 업무 기능의 서비스로 추출합니다. 업무 기능이 늘어나면 `application.writing`처럼 기능별 패키지로 나눕니다.
- **핸들러** — 같은 업무 기능의 처리를 여러 클래스로 나눌 때는 그 기능의 말단 패키지에 모읍니다. 메시지 수신처럼 외부 입력을 받는 핸들러는 `adapter.in`에 두고 입력 포트를 호출합니다.

### 접근 범위와 모듈 간 계약

| 접근 범위 | 적용 기준 |
| --- | --- |
| `private` | 한 클래스 안에서만 쓰는 필드와 메서드 |
| 패키지 접근(`package-private`) | 모듈 내부의 기본 공유 범위. 같은 말단 패키지의 서비스/핸들러/매퍼가 공유하는 내부 타입과 메서드 |
| `public` | 계층이나 패키지 경계를 넘어 호출해야 하는 포트/도메인 연산과 계약에 포함되는 타입. 여러 모듈에 제공하는 `global`/`shared`의 공개 계약 |

자바에서는 하위 패키지도 별개 패키지입니다. 내부 협력 코드가 같은 책임을 가지면 같은 말단 패키지에 둡니다. 예를 들어 `PostRepositoryAdapter`와 `PostPersistenceMapper`를 함께 두면 매퍼와 변환 메서드를 패키지 접근으로 둘 수 있습니다.

같은 BC의 웹 어댑터에서 입력 포트를 호출하거나 유스케이스에서 도메인 연산을 호출할 때는 `public` 계약을 사용합니다. **다른 BC에서 참조할 수 있는 범위는 제공 모듈이 공개한 입력 포트와 그 계약의 타입, 그리고 `global`/`shared`의 공개 계약으로 한정합니다.** 모듈 간 경계를 검증할 때는 접근 제한자와 함께 실제 타입 의존을 확인합니다. 예를 들어 다른 BC가 `public`인 `PostRepository`에 의존하면 게시글 모듈의 출력 포트를 직접 참조하므로 경계 위반입니다.

`global`/`shared`에는 여러 모듈이 사용하는 공통 계약을 두고 `public`으로 제공합니다. 특정 BC의 업무 규칙과 모델은 해당 모듈이 소유합니다.

## 2. 유스케이스 중심의 시스템 연결

### 코드 의존 방향

실선 화살표는 타입을 참조하는 방향입니다. 점선 화살표는 포트 계약을 구현하는 방향입니다.

```mermaid
flowchart LR
    Web["adapter.in.web"] --> In["application.port.in"]
    UseCase["application.writing"] -. 구현 .-> In
    UseCase --> Domain["domain"]
    UseCase --> Out["application.port.out"]
    Persistence["adapter.out.persistence"] -. 구현 .-> Out
    Out --> Domain
    Persistence --> Domain
```

입력 어댑터는 입력 포트를 통해 유스케이스를 호출합니다. 유스케이스는 도메인 메서드를 직접 호출하고, 저장이나 외부 시스템 호출이 필요하면 출력 포트를 사용합니다. 애플리케이션을 조립할 때 입력 포트에는 유스케이스 구현을, 출력 포트에는 어댑터 구현을 연결합니다. 저장소 포트에 도메인 모델을 선언하면 저장소 어댑터도 그 모델을 참조해 조회 결과를 복원하거나 확정된 상태를 저장합니다.

### 명령/조회 유스케이스의 책임

CQRS(Command Query Responsibility Segregation)를 적용하면 상태를 변경하는 명령과 정보를 반환하는 조회의 처리 모델과 출력 포트를 분리합니다. 헥사고날 아키텍처와 DDD는 각 경로의 모듈 경계와 업무 규칙을 정하는 데 사용합니다. 기본 구성에서는 명령과 조회가 같은 데이터베이스를 사용합니다. 조회 부하나 별도 확장 요구가 있을 때 조회 저장소 분리를 검토하고, 비동기로 동기화할 경우 조회에 반영되기까지의 지연을 고려합니다.

| 구분 | 명령 | 조회 |
| --- | --- | --- |
| 목적 | 게시글 작성처럼 업무 상태 변경 | 게시글 상세처럼 필요한 정보 조회 |
| 유스케이스 | 입력 변환, 트랜잭션 범위, 복원/도메인 연산/저장 순서 제어 | 접근 권한과 조회 조건 처리, 조회 포트 호출 |
| 핵심 모델 | 애그리거트가 불변조건을 검사하고 상태 전이를 수행 | 조회 모델이 호출자에게 필요한 필드와 집계 결과를 표현 |
| 출력 포트 | `PostRepository`로 애그리거트 조회/저장 | `PostQueryPort`로 조회에 필요한 데이터 요청 |
| 결과 | 새 게시글 ID를 담은 `WritePostResult` | 게시글 상세를 담은 `PostDetailResult` |

### 명령 실행 흐름(게시글 작성)

```mermaid
sequenceDiagram
    participant Client as 클라이언트
    participant Web as PostController
    participant UC as WritePostUseCase
    participant Post as Post
    participant Store as PostRepositoryAdapter
    participant DB as 데이터베이스

    Client->>Web: POST /posts
    Web->>UC: WritePost 호출
    UC->>Post: write(authorId, title, content)
    Post-->>UC: 생성된 Post
    UC->>Store: PostRepository.save 호출
    Store->>DB: 게시글 저장
    UC-->>Web: WritePostResult 반환
    Web-->>Client: WritePostResponse와 HTTP 201
```

1. `PostController`가 `WritePostRequest`에서 제목과 본문을 읽고 인증 주체에서 작성자 ID를 가져와 `WritePost`를 호출합니다.
2. `WritePostUseCase`가 트랜잭션을 시작하고, 전달받은 값으로 `Post.write()`를 호출합니다. `Post`는 제목과 본문이 비어 있지 않은지 검사하고 작성자를 포함한 초기 상태를 확정합니다. 기존 글을 수정하는 명령은 저장소 포트에서 애그리거트를 복원한 뒤 도메인 연산을 호출합니다.
3. 유스케이스가 생성된 게시글을 저장 포트에 넘기고 새 게시글 ID를 `WritePostResult`로 반환합니다. 컨트롤러는 `WritePostResponse`와 HTTP 201을 반환합니다.

### 조회 실행 흐름(게시글 조회)

```text
GET /posts/{postId}
  → PostController → GetPostDetail → GetPostDetailUseCase
  → PostQueryPort → PostQueryAdapter → 데이터베이스

PostQueryAdapter → PostDetailResult → GetPostDetailUseCase → PostController
```

1. `PostController`가 게시글 ID와 호출자 정보를 입력 포트에 전달합니다. `GetPostDetailUseCase`는 조회 권한과 필요한 조회 조건을 적용해 `PostQueryPort`를 호출합니다.
2. `PostQueryAdapter`는 게시글 ID/제목/본문/작성자 표시 이름을 조회합니다. 작성자 표시 이름을 같은 BC의 별도 테이블에서 관리하면 조인으로 가져올 수 있습니다. 조회 결과를 애그리거트 복원 없이 `PostDetailResult`로 구성합니다.
3. 유스케이스가 조회 결과를 반환하고, 컨트롤러가 `PostDetailResponse`와 HTTP 200을 반환합니다. 화면별 표시 형식이 필요하면 입력 어댑터에서 변환합니다.

조회가 게시글 수정 가능 여부처럼 업무 정책에 따른 판단을 반환해야 하면 기존 도메인 모델이나 도메인 서비스를 호출합니다. 조회 어댑터의 조인/필터/집계는 필요한 데이터를 구성하는 범위에 둡니다.

### 모듈 간 호출

다른 모듈의 기능이 필요하면 제공 모듈의 입력 포트를 호출합니다. 호출 모듈의 모델과 제공 모듈의 계약 사이에 변환이 필요하면 호출 모듈에 출력 포트를 두고, 연동 어댑터가 제공 모듈의 입력 포트를 호출해 결과를 변환합니다.

## 3. 패키지 경계별 데이터 구조

| 전달 경로 | 전달하는 데이터 | 변환 책임 |
| --- | --- | --- |
| 클라이언트 → `adapter.in.web` | 작성 요청은 `WritePostRequest`, 상세 조회는 경로의 `postId` | 컨트롤러가 요청 형식과 필수 값을 검사 |
| `adapter.in.web` → `application.port.in` | `WritePost`에 전달하는 작성자 ID/제목/본문과 같이 작업에 필요한 스칼라 값. 포트 계약에 명시된 값 객체도 전달 가능 | 컨트롤러가 HTTP 요청에서 입력 포트에 필요한 값 추출 |
| `application` → `application.port.out` → `adapter.out.persistence` | 조회에는 `PostId`, 저장에는 상태 변경을 마친 `Post` | 유스케이스가 기존 게시글을 불러올 때 `PostId`를 구성하고 저장 시점을 결정 |
| `adapter.out.persistence` ↔ 데이터베이스 | 저장소 내부의 `PostEntity`와 데이터베이스의 게시글 데이터 | 조회 시 매퍼가 저장 모델에서 `Post`를 복원. 쓰기 시 확정된 도메인 상태를 JPA 엔티티에 한 번만 매핑 |
| `adapter.out.persistence` → `application.port.out` → `application` | 복원한 `Post`. 자바 저장소 조회 포트는 조회 결과의 부재를 `Optional<Post>`로 표현 가능 | 어댑터가 포트 계약에 맞춰 반환하고, 유스케이스가 부재를 처리 |
| `application` → `domain` | 작성자 ID/제목/본문으로 `Post.write()` 호출. 수정 명령은 복원한 `Post`의 연산 호출 | 애그리거트가 규칙을 검사하고 초기 상태나 변경 상태를 확정 |
| `application` → `PostQueryPort` → `PostQueryAdapter` | `PostId`와 조회에 필요한 접근 조건 | 유스케이스가 조건을 결정하고 조회 어댑터가 쿼리에 적용 |
| `PostQueryAdapter` → `PostQueryPort` → `application` | `PostDetailResult` | 조회 어댑터가 조회 결과를 애플리케이션 조회 모델로 변환 |
| `application.port.in` → `adapter.in.web` | 새 게시글 ID를 담은 `WritePostResult` 또는 게시글 상세를 담은 `PostDetailResult` | 유스케이스가 작업에 맞는 결과를 반환 |
| `adapter.in.web` → 클라이언트 | `WritePostResponse`와 HTTP 201 또는 `PostDetailResponse`와 HTTP 200 | 컨트롤러가 결과를 응답 본문으로 변환하고 요청 처리 메서드에서 `ResponseEntity`를 생성 |

외부 시스템을 호출하는 출력 어댑터에도 같은 경계를 적용합니다. 어댑터가 내부 포트의 입력을 외부 요청 형식으로 바꾸고, 응답이나 SDK 타입을 내부 포트의 반환 타입으로 변환합니다.

자바에서 웹 요청/응답에는 각각 `Request`/`Response`를, 애플리케이션 작업 결과에는 `Result`를 붙입니다. 각 타입은 별도 파일의 최상위 타입으로 선언합니다. 도메인 메서드가 계약상 돌려줘야 하는 값이 없으면 예외를 던집니다.

### 도메인 객체와 영속 엔티티

도메인 객체와 영속 엔티티(Persistence Entity)는 별도 타입으로 선언합니다. `Post`는 `domain`에 두고 게시글 작성 규칙과 상태를 관리합니다. `PostEntity`는 `adapter.out.persistence`에 두고 JPA의 테이블/컬럼/연관관계 매핑을 관리합니다. 유스케이스와 저장소 포트의 시그니처에는 `Post`/`PostId`처럼 내부 계약의 타입을 사용합니다. 영속 엔티티는 저장소 어댑터 내부에서 사용합니다.

### 저장소 조합과 이름

저장소 어댑터는 출력 포트를 구현하고, 필요한 Spring Data JPA 저장소와 매퍼를 조합해 작업을 수행합니다. 영속 엔티티를 여러 종류 다루면 각 JPA 저장소는 자신이 다루는 영속 엔티티 이름을 기준으로 이름을 붙입니다. 예를 들어 `PostRepositoryAdapter`는 필요한 경우 `SpringDataJpaPostRepository`와 `SpringDataJpaPostTagRepository`를 함께 사용합니다.

| 역할 | 이름 형식 | 게시글 예시 |
| --- | --- | --- |
| 저장소 출력 포트 | `<애그리거트>Repository` | `PostRepository` |
| 저장소 어댑터 | `<포트 이름>Adapter` | `PostRepositoryAdapter` |
| Spring Data JPA 저장소 | `SpringDataJpa<영속 모델 이름>Repository` | `SpringDataJpaPostRepository` |
| 영속 엔티티 | `<영속 모델 이름>Entity` | `PostEntity` |
| 영속 매퍼 | `<변환 대상 도메인 모델>PersistenceMapper` | `PostPersistenceMapper` |

매퍼는 저장소 어댑터와 같은 말단 패키지에 두고 패키지 접근으로 선언합니다. 조회 시 `toDomain(entity)`로 도메인 객체를 복원합니다. 쓰기 시 도메인 연산이 확정한 상태를 신규 저장이면 `toEntity(domain)`으로 생성하고, 이미 관리 중인 엔티티를 갱신하면 `updateEntity(domain, entity)`로 반영합니다. 각 쓰기 경로에서 매핑은 한 번만 수행합니다.

## 4. 유스케이스 전환 완료 기준

- 실제 입력 경로가 입력 포트를 거쳐 유스케이스에 도달하고, 업무 규칙과 상태 변경은 해당 BC의 도메인에서 수행됩니다.
- 도메인/서비스/핸들러를 분리한 자리마다 책임이 드러납니다. 클래스 내부 구현은 `private`, 같은 말단 패키지의 협력은 패키지 접근, 경계를 넘는 계약은 `public`으로 제한합니다.
- 변경한 경로의 모듈 간 의존은 제공 모듈의 공개 입력 계약과 `global`/`shared`의 공개 계약으로 설명할 수 있습니다. 이를 확인할 때는 메서드 호출과 함께 import와 계약에 노출된 타입을 살핍니다.
- 전환한 경로에서 요청과 응답 계약, 저장되는 상태, 유지해야 할 외부 동작을 확인합니다.
