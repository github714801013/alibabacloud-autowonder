# syntax=docker/dockerfile:1
ARG AUTOWONDER_RUNTIME_IMAGE=harbor.saas.ch999.cn:1088/common/jiuji-java-semeru-jdk21:20260421@sha256:1c316b04dacbf86adcf268ada6c5e298df5b637671b3b1538cbdb648a5eb9af9
FROM --platform=$BUILDPLATFORM maven:3.9.9-eclipse-temurin-21 AS build

# npm 包走国内镜像，覆盖 frontend/.npmrc 固定的 registry.npmjs.org，避免 npm ci 空闲超时。
ENV npm_config_registry=https://registry.npmmirror.com \
    npm_config_replace_registry_host=always

# 国内镜像源：Maven 走阿里云，Node/npm 由下方构建参数指向 npmmirror。
RUN printf '%s\n' \
    '<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"><mirrors><mirror>' \
    '<id>aliyun</id><mirrorOf>*</mirrorOf>' \
    '<url>https://maven.aliyun.com/repository/public</url>' \
    '</mirror></mirrors></settings>' > /opt/maven-settings.xml

WORKDIR /workspace
# 依赖层：只复制依赖描述，依赖未变时复用缓存；构建阶段跳过测试。
COPY pom.xml VERSION ./
COPY qca-sdk-isolated ./qca-sdk-isolated
COPY frontend/package.json frontend/package-lock.json ./frontend/
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -s /opt/maven-settings.xml -DskipGitCommitId=true -DskipTests -DskipFrontend=true \
        dependency:go-offline || true

COPY frontend ./frontend
COPY src ./src
COPY docs ./docs
COPY scripts ./scripts
COPY APP-META ./APP-META
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=cache,target=/root/.cache/auto-wonder/npm \
    mvn -B -s /opt/maven-settings.xml -DskipGitCommitId=true -DskipTests \
        -Dnode.download.root=https://npmmirror.com/mirrors/node/ \
        -Dnpm.download.root=https://registry.npmmirror.com/npm/-/ \
        package

FROM ${AUTOWONDER_RUNTIME_IMAGE}

RUN addgroup -S autowonder && \
    adduser -S -G autowonder -h /app autowonder && \
    mkdir -p /app/logs && chown autowonder:autowonder /app/logs

WORKDIR /app
COPY --from=build /workspace/target/auto-wonder.jar /app/auto-wonder.jar

USER autowonder
EXPOSE 7001

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/auto-wonder.jar"]
