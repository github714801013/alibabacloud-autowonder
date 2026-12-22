package com.aliyun.autowonder.runtimeinstance;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;

class RuntimeReleaseControllerTest {
    @Test
    void fixedFieldGoSigningBytesAndLocalTrustedEd25519Vector() throws Exception {
        var m =
                new RuntimeReleaseController.UnsignedManifest(
                        1,
                        "r<&\u2028",
                        "darwin",
                        "arm64",
                        "http://127.0.0.1:1/artifact?a=1&b=2",
                        "a".repeat(64),
                        "runtime",
                        1,
                        "local-test",
                        List.of(
                                new RuntimeReleaseController.ComponentDigest(
                                        "runtime", "b".repeat(64))));
        String expected =
                "{\"schema\":1,\"releaseKey\":\"r\\u003c\\u0026\\u2028\",\"os\":\"darwin\",\"arch\":\"arm64\",\"artifactURL\":\"http://127.0.0.1:1/artifact?a=1\\u0026b=2\",\"digest\":\""
                        + "a".repeat(64)
                        + "\",\"entrypoint\":\"runtime\",\"bootstrapABI\":1,\"keyId\":\"local-test\",\"components\":[{\"path\":\"runtime\",\"digest\":\""
                        + "b".repeat(64)
                        + "\"}]}";
        assertEquals(
                expected,
                new String(
                        RuntimeReleaseController.signingBytes(m),
                        java.nio.charset.StandardCharsets.UTF_8));
        var key =
                KeyFactory.getInstance("Ed25519")
                        .generatePrivate(
                                new PKCS8EncodedKeySpec(
                                        HexFormat.of()
                                                .parseHex(
                                                        "302e020100300506032b6570042204209d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")));
        var signed = RuntimeReleaseController.sign(m, key);
        var publicKey =
                KeyFactory.getInstance("Ed25519")
                        .generatePublic(
                                new X509EncodedKeySpec(
                                        HexFormat.of()
                                                .parseHex(
                                                        "302a300506032b6570032100d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")));
        var verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey);
        verifier.update(RuntimeReleaseController.signingBytes(m));
        assertTrue(verifier.verify(Base64.getDecoder().decode(signed.signature())));
        Files.writeString(
                Path.of("target/p2-java-signed-manifest.json"),
                new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(signed));
    }

    @SuppressWarnings("unchecked")
    @Test
    void defaultsToManaged0415WhileExplicitConfigurationStillOverridesRecommendation() throws Exception {
        var releases = new RuntimeReleaseController("", "", new NpmRuntimeReleaseReader("", "", "",
                uri -> { throw new AssertionError("default version check must not access npm"); }));
        assertEquals("0.4.15", releases.recommendedVersion());
        assertEquals("${autowonder.runtime.new-runtime-recommended-version:0.4.15}",
                RuntimeReleaseController.class.getDeclaredField("managedRecommendedVersion")
                        .getAnnotation(org.springframework.beans.factory.annotation.Value.class).value());
        Map<String, Object> root = new org.yaml.snakeyaml.Yaml()
                .load(Files.readString(Path.of("src/main/resources/application.yml")));
        Map<String, Object> runtime = (Map<String, Object>) ((Map<String, Object>) root.get("autowonder")).get("runtime");
        assertEquals("${AUTOWONDER_NEW_RUNTIME_RECOMMENDED_VERSION:0.4.15}",
                runtime.get("new-runtime-recommended-version"));
        org.springframework.test.util.ReflectionTestUtils.setField(releases, "managedRecommendedVersion", "0.4.11");
        assertEquals("0.4.11", releases.recommendedVersion());
    }

    @Test
    void springEnvironmentBindsPrereleaseRecommendationFromApplicationYml() {
        // 通过真实 Spring 环境验证 application.yml 占位符绑定到目标属性，而非仅靠反射设值
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withInitializer(new org.springframework.boot.test.context.ConfigDataApplicationContextInitializer())
                .withUserConfiguration(RuntimeReleaseController.class)
                .withBean(NpmRuntimeReleaseReader.class, () -> new NpmRuntimeReleaseReader("", "", ""))
                .withPropertyValues("spring.config.location=file:src/main/resources/application.yml",
                        "AUTOWONDER_NEW_RUNTIME_RECOMMENDED_VERSION=0.4.15-1")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertEquals("0.4.15-1", context.getBean(RuntimeReleaseController.class).recommendedVersion());
                });
    }

    @Test
    void injectedPrereleaseRecommendationUses04151WithoutChangingTheDefault() throws Exception {
        var root = Files.createTempDirectory("p2-prerelease-catalog-");
        try {
            Files.write(root.resolve("key.pk8"), HexFormat.of().parseHex(
                    "302e020100300506032b6570042204209d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60"));
            var candidate = new RuntimeReleaseController.UnsignedManifest(1, "0.4.15-1", "linux", "amd64",
                    "http://127.0.0.1/d", "d".repeat(64), "runtime", 1, "test",
                    List.of(new RuntimeReleaseController.ComponentDigest("runtime", "b".repeat(64))));
            var file = root.resolve("catalog.json");
            Files.writeString(file, new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(List.of(candidate)));
            var releases = new RuntimeReleaseController(file.toString(), root.resolve("key.pk8").toString(),
                    new NpmRuntimeReleaseReader("", "", "", uri -> { throw new AssertionError("explicit local catalog must not access npm"); }));
            assertNotEquals("0.4.15-1", releases.recommendedVersion());
            org.springframework.test.util.ReflectionTestUtils.setField(releases, "managedRecommendedVersion", "0.4.15-1");
            assertEquals("0.4.15-1", releases.recommendedVersion());
            assertEquals("0.4.15-1", releases.recommended("linux", "amd64").releaseKey());
            assertEquals("0.4.15-1", releases.byRelease("0.4.15-1", "linux", "amd64").releaseKey());
        } finally {
            try (var files = Files.list(root)) { for (var file : files.toList()) Files.delete(file); }
            Files.delete(root);
        }
    }

    @Test
    void opaqueRecommendationExplicitUnknownAndAmbiguousCatalogTargets() throws Exception {
        var root = Files.createTempDirectory("p2-release-catalog-");
        try {
            Files.write(
                    root.resolve("key.pk8"),
                    HexFormat.of()
                            .parseHex(
                                    "302e020100300506032b6570042204209d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60"));
            var first =
                    new RuntimeReleaseController.UnsignedManifest(
                            1,
                            "opaque-candidate",
                            "linux",
                            "arm64",
                            "http://127.0.0.1/a",
                            "a".repeat(64),
                            "runtime",
                            1,
                            "test",
                            List.of(
                                    new RuntimeReleaseController.ComponentDigest(
                                            "runtime", "b".repeat(64))));
            var second =
                    new RuntimeReleaseController.UnsignedManifest(
                            1,
                            "0.4.1",
                            "linux",
                            "arm64",
                            "http://127.0.0.1/b",
                            "c".repeat(64),
                            "runtime",
                            1,
                            "test",
                            first.components());
            var recommended =
                    new RuntimeReleaseController.UnsignedManifest(
                            1,
                            "0.4.15",
                            "linux",
                            "arm64",
                            "http://127.0.0.1/c",
                            "d".repeat(64),
                            "runtime",
                            1,
                            "test",
                            first.components());
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            var file = root.resolve("catalog.json");
            Files.writeString(file, json.writeValueAsString(List.of(first, second, recommended)));
            var releases =
                    new RuntimeReleaseController(
                            file.toString(), root.resolve("key.pk8").toString(),
                            new NpmRuntimeReleaseReader("","","",uri->{throw new AssertionError("explicit local catalog must not access npm");}));
            assertFalse(releases.usesNpmRegistry());
            assertEquals("0.4.15", releases.recommendedVersion());
            assertEquals("0.4.15", releases.recommended("linux", "arm64").releaseKey());
            assertEquals(
                    "0.4.1",
                    releases.byRelease("0.4.1", "linux", "arm64").releaseKey());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> releases.byRelease("unknown", "linux", "arm64"));
            Files.writeString(file, json.writeValueAsString(List.of(first, first)));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> releases.byRelease("opaque-candidate", "linux", "arm64"));
        } finally {
            try (var files = Files.list(root)) {
                for (var file : files.toList()) Files.delete(file);
            }
            Files.delete(root);
        }
    }
}
