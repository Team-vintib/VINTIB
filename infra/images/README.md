# 외부 이미지 미러

compose가 쓰는 외부 이미지를 팀 레지스트리 `ghcr.io/team-vintib`에 복사해 두고, compose는 그 주소를 digest까지 적어 가리킨다. 원래 레지스트리에서 이미지가 사라지거나 같은 태그의 내용이 바뀌어도 새로 clone한 곳에서 같은 이미지로 뜬다. MinIO가 커뮤니티 이미지 배포를 중단해 `docker compose up`이 실패한 적이 있다.

## 목록

| 이름 | 태그 | 원본 | 플랫폼 |
| --- | --- | --- | --- |
| `postgres` | `18-alpine` | Docker Hub `postgres` | 원본 그대로(amd64·arm64 등) |
| `pgvector` | `pg18` | Docker Hub `pgvector/pgvector` | 원본 그대로(amd64·arm64) |
| `redis` | `8.8-alpine` | Docker Hub `redis` | 원본 그대로(amd64·arm64 등) |
| `livekit-server` | `v1.9.1` | Docker Hub `livekit/livekit-server` | 원본 그대로(amd64·arm64) |
| `caddy` | `2-alpine` | Docker Hub `caddy` | 원본 그대로(amd64·arm64 등) |
| `minio` | `RELEASE.2025-09-07T16-13-09Z` | 원래 레지스트리에서 사라짐. 팀이 갖고 있던 사본 | **amd64만** |

- digest는 `mirror-images.sh`의 `IMAGES`에 있다. Docker Hub 이미지는 인덱스째 복사하므로 digest가 원본과 같다.
- MinIO는 수정하지 않은 원본 이미지이고 라이선스는 AGPL-3.0이다. 소스는 [minio/minio의 같은 태그](https://github.com/minio/minio/tree/RELEASE.2025-09-07T16-13-09Z)에 있다. 사본에 amd64 내용만 있어서 ARM(Apple Silicon 등)에서는 에뮬레이션으로 돈다.

## 올리기

Docker Desktop(buildx 포함)과 `write:packages` 권한이 있는 GitHub 토큰이 필요하다.

```bash
docker login ghcr.io
bash infra/images/mirror-images.sh          # 전부
bash infra/images/mirror-images.sh redis    # 하나만
```

digest까지 확인한 뒤 compose에 적을 주소를 출력한다. 이미 올라가 있으면 건너뛰므로 중간에 멈춰도 다시 돌리면 이어서 한다. 전부 올리면 약 1.8GB다. Docker Hub는 로그인하지 않으면 내려받기 횟수를 제한하고(429 Too Many Requests), 플랫폼마다 한 번씩 세어 전부 올리는 데 약 60회가 든다. 걸리면 한 시간쯤 뒤에 다시 돌리거나 `docker login`으로 Docker Hub에도 로그인한다.

새로 만든 패키지는 비공개라 GitHub의 패키지 설정에서 공개로 바꿔야 로그인 없이 받을 수 있다. `Public`을 고를 수 없으면 organization 설정의 Packages → Package creation에서 `Public`이 꺼져 있는 것이다. 공개한 패키지는 비공개로 되돌릴 수 없다.

## 버전 올리기

1. 새 digest를 본다: `docker buildx imagetools inspect <원본>:<태그>`
2. `mirror-images.sh`의 태그와 digest를 고치고 스크립트를 돌린다.
3. 출력된 주소로 compose의 `image`를 바꾼다.

예전 digest를 쓰는 커밋으로 되돌릴 수 있게 GHCR의 예전 버전은 지우지 않는다.
