#!/bin/sh
# Build the image from this checkout, tag it with the Git version, apply new
# database migrations and start the stack. Earlier builds stay available under
# their version tags for a rollback.
set -eu
cd "$(dirname "$0")/../.."
. docs/community/compose.sh

# Same expression as the `image:` line of the Compose file, so the version tag
# lands on the image that `up` starts.
image=${AUTOWONDER_IMAGE:-localhost/autowonder-community:${AUTOWONDER_IMAGE_TAG:-local}}
version_tag=$(git describe --tags --always --dirty 2>/dev/null || echo local)
if [ "${AUTOWONDER_DEPLOYMENT:-}" = local-s3 ]; then
  version_tag="$version_tag-local-s3"
fi
compose build
docker tag "$image" "localhost/autowonder-community:$version_tag"
docs/community/upgrade-db.sh
compose up -d --wait
