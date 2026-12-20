# Actor와 Fixture

테스트 본문에서 누가 어떤 관계로 어떤 행위를 하는지 읽을 수 있도록 다음 책임을 유지합니다.

| 구성 요소 | 책임 | 게시글 예시 |
| --- | --- | --- |
| Actor | 업무 주체와 대상의 관계를 표현하고 그 주체의 행위를 실행 | `owner.hasPost()`, `otherUser.cannotEditBody(post, newBody)` |
| Fixture | 값, 도메인 객체의 상태, DB 데이터와 관계를 준비 | 지정한 사용자 ID로 게시글을 생성하는 `PostFixture.writtenBy(userId)` |
| Behavior | Actor가 실행하는 핵심 행위(Action)와 기대 결과의 검증을 결합 | `canEditBody()`에서 수정 호출과 새 본문 검증 |
| 도메인 객체 | 업무 행위의 대상이며 실제 도메인 규칙을 실행 | `Post.editBody(userId, newBody)` |

기본적으로 Actor가 Fixture를 사용합니다. `has...()`는 사전 조건(Given)을 만들고,
`can...()`과 `cannot...()`은 행위와 검증(When + Then)을 묶습니다.
HTTP 계약에서는 요청과 응답 검증을, 인수 테스트에서는 유스케이스 호출과 업무 효과 검증을 묶을 수 있습니다.

한 시나리오에는 핵심 행위 하나를 둡니다. 결과를 결정하는 입력과 여러 Actor의 선행 행위는 테스트 본문에 드러냅니다.
예를 들어 소유권을 확인할 때는 작성자와 다른 사용자의 ID가 달라야 합니다.
결과에 관여하지 않는 제목과 본문에는 Fixture 기본값을 사용합니다. 기존 본문이나 게시글 상태가 핵심 조건이면 그 값을 본문에서 지정합니다.

```java
@Test
void 작성자가_본문을_수정하면_새_본문이_반영됩니다() {
    var post = owner.hasPost();

    owner.canEditBody(post, "수정할 본문");
}

@Test
void 다른_사용자가_본문을_수정하면_소유권_위반으로_거부됩니다() {
    var post = owner.hasPost();

    otherUser.cannotEditBody(post, "수정할 본문");
}
```

이 예시에서 `hasPost()`는 Actor의 ID를 `PostFixture.writtenBy(id)`에 전달합니다.
`canEditBody()`는 `post.editBody(id, newBody)`를 실행하고 `post.body()`를 검증합니다.
`cannotEditBody()`는 같은 행위에서 `PostEditForbiddenException`이 발생해야 통과합니다.

## 인수 테스트의 초기 상태

| 확인할 조건 | 초기 상태 구성 |
| --- | --- |
| 작성에서 수정으로 이어지는 업무 흐름 | Actor에서 실제 `WritePost`를 호출해 게시글 준비. 선행 유스케이스 동작에도 의존 |
| 이미 작성된 게시글의 수정 | Actor에서 DB Fixture에 사용자 ID를 전달해 사용자와 게시글의 작성자 관계를 저장 |

두 방식 모두 `owner.hasPost()`로 표현할 수 있습니다. 검증할 행위는 실제 입력 포트로 실행합니다.
상태 자체가 핵심 조건이거나 업무 주체와 관련 없는 준비라면 테스트 본문에서 Fixture를 직접 사용할 수 있습니다.
별도 Fixture 클래스와 Actor Factory는 준비를 재사용하거나 책임을 나눌 필요가 있을 때 도입합니다.
예를 들어 사용자 준비가 반복되면 `UserFixtures`가 사용자를 생성하고 `ActorFactory`가 사용자 ID와 필요한 서비스를 Actor에 연결합니다.
