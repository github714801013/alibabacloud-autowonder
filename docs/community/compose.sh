# Sourced from the repository root by the community deployment scripts.
compose() {
  if [ "${AUTOWONDER_DEPLOYMENT:-}" = local-s3 ]; then
    docker compose --env-file docs/community/.env.local-s3 \
      -f docs/community/docker-compose.yml -f docs/community/docker-compose.local-s3.yml "$@"
  else
    docker compose -f docs/community/docker-compose.yml "$@"
  fi
}
