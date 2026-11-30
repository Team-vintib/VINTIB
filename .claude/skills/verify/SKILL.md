---
name: verify
description: Run the backend verification (full Gradle build with all tests) before calling any BE change done. Use after editing BE/ code, before committing, or when the user asks to verify or run the tests.
---

# BE 검증

`BE/`를 바꿨다면 커밋 전에 이 순서로 실행하고, 전부 통과해야 완료로 본다. PR을 열면 GitHub Actions(`.github/workflows/be-ci.yml`)가 같은 `./gradlew build`를 돈다(BE를 바꾸지 않은 PR은 빌드를 건너뛰고 통과). 두 곳의 명령을 같게 유지한다.

## 1. Docker

테스트가 쓰는 PostgreSQL·Redis는 Testcontainers가 테스트 JVM에서 띄운다(`BE/src/test/java/com/ssafy/backend/support/TestcontainersInitializer.java`). Docker Desktop만 켜져 있으면 되고, compose로 미리 띄울 것은 없다. MinIO는 쓰지 않는다(`aws.s3.endpoint`를 비워 `S3BucketInitializer`가 건너뛴다).

```bash
docker info > /dev/null && echo "docker ok"
```

## 2. 빌드 + 테스트

```bash
cd BE
./gradlew build --no-daemon
```

- 반복 중에는 `./gradlew compileJava compileTestJava` 또는 `./gradlew test --tests '<클래스명>'`으로 좁힌다.
- 완료 판단은 반드시 위 전체 빌드로 한다.
- 테스트가 끝나면 커버리지 리포트가 만들어진다: `BE/build/reports/jacoco/test/html/index.html`(XML은 같은 폴더의 `jacocoTestReport.xml`). 문턱은 없다.

## 3. 테스트 수 확인

```bash
grep -r "@Test" BE/src/test --include=*.java | wc -l
```

줄었다면 이유를 커밋 메시지에 적는다.

## 4. 실패하면

- 컴파일 실패: 에러의 파일·라인을 고치고 `compileJava compileTestJava`로 다시 확인한다.
- 테스트 실패: `BE/build/reports/tests/test/index.html` 또는 `BE/build/test-results/test/*.xml`에서 원인을 본다. DB 접속 실패는 Hibernate가 "Unable to determine Dialect"로 덮어쓰므로 Docker가 켜져 있는지부터 확인한다(Testcontainers가 컨테이너를 못 띄우면 모든 `@SpringBootTest`가 컨텍스트 로드에서 실패한다).
- 통과할 때까지 반복한다. 실패한 채로 완료를 보고하지 않는다.

## 완료 기준

`BUILD SUCCESSFUL`과 테스트 수 유지. 보고에 실행한 테스트 수를 적는다.
