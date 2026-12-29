[smol-toml 1.9.1](https://www.npmjs.com/package/smol-toml/v/1.9.1)의
`dist/parse.js`와 이 모듈에서 사용하는 JavaScript 파일을 포함합니다. `primitive.js`에서 줄 끝 공백 하나를 제거했습니다.
[BSD-3-Clause 라이선스](LICENSE)를 따릅니다.

갱신할 때는 임시 디렉터리에서 다음 명령을 실행합니다.
압축을 푼 파일을 이 디렉터리에 복사하고 버전과 의존 파일 목록을 확인합니다.

```bash
npm pack smol-toml@1.9.1
tar xf smol-toml-1.9.1.tgz package/LICENSE package/dist/{parse,struct,extract,util,error,date,primitive}.js
```
