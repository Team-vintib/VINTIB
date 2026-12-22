#!/usr/bin/env bash
# compose 가 쓰는 외부 이미지를 팀 레지스트리(GHCR)에 복사하고, compose 에 적을 주소를 출력한다.
#
#   docker login ghcr.io                                          # write:packages 권한이 있는 토큰
#   bash infra/images/mirror-images.sh                            # 전부
#   bash infra/images/mirror-images.sh redis caddy                # 이름을 주면 그것만
#   REGISTRY=localhost:5000 bash infra/images/mirror-images.sh    # 다른 레지스트리로 시험
#
# 원본을 digest 로 고정해 두어 언제 다시 돌려도 같은 이미지가 올라간다. 이미 있으면 건너뛴다.
# 버전을 올리는 법과 이미지 출처는 같은 폴더의 README.md.
set -euo pipefail

REGISTRY=${REGISTRY:-ghcr.io/team-vintib}

# 이름|태그|원본 저장소|digest
IMAGES=(
    "postgres|18-alpine|docker.io/library/postgres|sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5"
    "pgvector|pg18|docker.io/pgvector/pgvector|sha256:63e9cea029fb69c2afb405eadc3e39e40d0619028d7745d203c04fd3352d3f2d"
    "redis|8.8-alpine|docker.io/library/redis|sha256:4b830f6ad71812b89ad3b7763b41db50258020b466deed3be33cfd60b40a0180"
    "livekit-server|v1.9.1|docker.io/livekit/livekit-server|sha256:c039a1bfa154c8479ac369c380665638e92a7e9531e69664549c0c0d3eb65e63"
    "caddy|2-alpine|docker.io/library/caddy|sha256:003a97808e781aa9f7e75cc2f43d34d461099031faf5e20faefb9f61126836f0"
    # 원래 레지스트리에서 사라져 로컬 Docker 에 있는 사본을 올린다. 사본이 linux/amd64 뿐이라 그 매니페스트만 올라간다.
    "minio|RELEASE.2025-09-07T16-13-09Z|local|sha256:a1a8bd4ac40ad7881a245bab97323e18f971e4d4cba2c2007ec1bedd21cbaba2"
)

fail() { echo "[mirror] !! $*" >&2; exit 1; }

# buildx 는 --format 이 '{{.Manifest' 로 시작하면 템플릿을 무시하고 전체 정보를 출력한다. 그래서 printf 를 쓴다.
remote_digest() { docker buildx imagetools inspect "$1" --format '{{printf "%s" .Manifest.Digest}}' 2>/dev/null || true; }

wanted() {
    [ "$#" -gt 1 ] || return 0
    local name=$1 arg
    shift
    for arg in "$@"; do [ "$arg" = "$name" ] && return 0; done
    return 1
}

for arg in "$@"; do
    printf '%s\n' "${IMAGES[@]}" | cut -d'|' -f1 | grep -qxF -- "$arg" || fail "목록에 없는 이름: $arg"
done

mirrored=()
for entry in "${IMAGES[@]}"; do
    IFS='|' read -r name tag source digest <<< "$entry"
    wanted "$name" "$@" || continue
    target="$REGISTRY/$name:$tag"

    if [ "$(remote_digest "$target")" = "$digest" ]; then
        echo "[mirror] $target 이미 있음"
    elif [ "$source" = local ]; then
        local_image="minio/minio:$tag"
        docker image inspect "$local_image" >/dev/null 2>&1 || fail "$local_image 사본이 로컬 Docker 에 없다"
        echo "[mirror] $local_image(로컬 사본) → $target"
        docker tag "$local_image" "$target"
        docker push --platform linux/amd64 "$target"
    else
        # docker pull/push 는 이 PC 의 플랫폼만 옮긴다. 레지스트리끼리 복사하면 모든 플랫폼과 digest 가 그대로 간다.
        echo "[mirror] $source@$digest → $target"
        docker buildx imagetools create --tag "$target" "$source@$digest"
    fi

    actual=$(remote_digest "$target")
    [ "$actual" = "$digest" ] || fail "$target 의 digest 가 다르다: 기대 $digest, 실제 ${actual:-없음}"
    mirrored+=("$target@$digest")
done

echo
echo "[mirror] 확인 끝. compose 에 적을 주소:"
printf '%s\n' "${mirrored[@]}"
