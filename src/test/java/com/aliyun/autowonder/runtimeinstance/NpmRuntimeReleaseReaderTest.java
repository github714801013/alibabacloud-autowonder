package com.aliyun.autowonder.runtimeinstance;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import org.apache.commons.compress.archivers.tar.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NpmRuntimeReleaseReaderTest {
    @TempDir Path temp;
    final ObjectMapper json = new ObjectMapper();
    final String registry = "https://registry.npmjs.org";
    final String gateway = "https://platform.example";
    final String version = "0.4.0";
    final String name = "@alicloud/autowonder-managed-linux-arm64";
    final Map<URI, byte[]> responses = new HashMap<>();
    final List<URI> requested = new ArrayList<>();
    KeyPair keys;
    Path publicKey;
    ObjectNode metadata;
    RuntimeReleaseController.SignedManifest manifest;
    byte[] runtime;
    NpmRuntimeReleaseReader reader;

    @BeforeEach void fixture() throws Exception {
        keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        publicKey = temp.resolve("trusted.pem");
        Files.writeString(publicKey, "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----\n");
        runtime = "verified inner runtime archive".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        manifest = signed(gateway + "/api/runtime-artifacts/linux/arm64/" + version, keys);
        metadata = json.createObjectNode().put("name", name).put("version", version);
        metadata.set("autowonderManifest", json.valueToTree(manifest));
        metadata.putObject("dist").put("tarball", tarball().toString());
        publishMetadata();
        responses.put(tarball(), pack(List.of("package/runtime.tar.gz"), runtime, false));
        reader = new NpmRuntimeReleaseReader(registry, gateway, publicKey.toString(), uri -> {
            requested.add(uri);
            byte[] bytes = responses.get(uri);
            if (bytes == null) throw new IOException("unexpected request");
            return new ByteArrayInputStream(bytes);
        });
    }

    URI metadataURL() { return URI.create(registry + "/@alicloud%2Fautowonder-managed-linux-arm64/" + version); }
    URI tarball() { return URI.create(registry + "/" + name + "/-/autowonder-managed-linux-arm64-" + version + ".tgz"); }
    void publishMetadata() throws Exception { responses.put(metadataURL(), json.writeValueAsBytes(metadata)); }
    RuntimeReleaseController.SignedManifest signed(String url, KeyPair signer) throws Exception {
        return RuntimeReleaseController.sign(new RuntimeReleaseController.UnsignedManifest(1, version, "linux", "arm64", url,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(runtime)), "runtime", 1, "existing-key",
                List.of(new RuntimeReleaseController.ComponentDigest("runtime", "b".repeat(64)))), signer.getPrivate());
    }

    @Test void readsOnlyExactVersionAndPreservesPublisherSignatureWithoutLocalReleaseRegistration() {
        var releases = new RuntimeReleaseController("", "", reader);
        assertEquals(manifest, releases.byRelease(version, "linux", "arm64"));
        assertEquals(manifest, releases.exact(version, manifest.digest(), "linux", "arm64"));
        assertThrows(IllegalArgumentException.class, () -> releases.exact(version, "c".repeat(64), "linux", "arm64"));
        assertTrue(requested.stream().allMatch(metadataURL()::equals));
    }

    @Test void portableManifestNeedsNoGatewayAndPreservesSignedBytes() throws Exception {
        var portable = signed("/api/runtime-artifacts/linux/arm64/" + version, keys);
        metadata.set("autowonderManifest", json.valueToTree(portable)); publishMetadata();
        var portableReader = new NpmRuntimeReleaseReader(registry, "", publicKey.toString(),
                uri -> new ByteArrayInputStream(responses.get(uri)));
        assertEquals(portable, portableReader.byRelease(version, "linux", "arm64"));
        try (var artifact = portableReader.artifact(version, "linux", "arm64")) {
            assertArrayEquals(runtime, Files.readAllBytes(artifact.path()));
        }
        assertThrows(IllegalArgumentException.class, () -> new RuntimeReleaseController("", "", portableReader)
                .byRelease("latest", "linux", "arm64"));
    }

    RuntimeReleaseController.UnsignedManifest registryManifest() {
        return new RuntimeReleaseController.UnsignedManifest(1,version,"linux","arm64",
                "/api/runtime-artifacts/linux/arm64/"+version,manifest.digest(),"runtime",1,"npm-integrity-v1",manifest.components());
    }

    byte[] registryArchive(RuntimeReleaseController.UnsignedManifest baked) throws Exception {
        var pkg=json.createObjectNode().put("name",name).put("version",version);
        pkg.set("autowonderManifest",json.valueToTree(baked));
        return packFiles(Map.of("package/package.json",json.writeValueAsBytes(pkg),"package/runtime.tar.gz",runtime));
    }

    void publishRegistryRelease(byte[] archive) throws Exception {
        metadata.set("autowonderManifest",json.valueToTree(registryManifest()));
        ((ObjectNode)metadata.get("dist")).put("integrity","sha512-"+Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(archive)));
        responses.put(tarball(),archive);publishMetadata();
    }

    @Test void defaultRegistryTrustNeedsNoSigningKeysAndVerifiesCompleteOuterArchive() throws Exception {
        byte[] archive=registryArchive(registryManifest());publishRegistryRelease(archive);
        var subject=new NpmRuntimeReleaseReader("","","",uri->new ByteArrayInputStream(responses.get(uri)));
        assertTrue(subject.enabled());
        var value=subject.byRelease(version,"linux","arm64");
        assertEquals("npm-integrity-v1",value.keyId());assertNull(value.signature());
        try(var artifact=subject.artifact(version,"linux","arm64")){assertArrayEquals(runtime,Files.readAllBytes(artifact.path()));}
        byte[] trailing=Arrays.copyOf(archive,archive.length+4096);trailing[trailing.length-1]=7;
        responses.put(tarball(),trailing);
        assertThrows(IllegalArgumentException.class,()->subject.artifact(version,"linux","arm64"));
        // Even bytes beyond gzip/tar EOF belong to dist.integrity.
        publishRegistryRelease(trailing);
        try(var artifact=subject.artifact(version,"linux","arm64")){assertArrayEquals(runtime,Files.readAllBytes(artifact.path()));}
    }

    @Test void readsPrereleaseManifestVersion04151FromDefaultRegistryTrust() throws Exception {
        String release = "0.4.15-1";
        String packageName = "@alicloud/autowonder-managed-linux-amd64";
        String metadataUrl = registry + "/@alicloud%2Fautowonder-managed-linux-amd64/" + release;
        String tarballUrl = registry + "/" + packageName + "/-/autowonder-managed-linux-amd64-" + release + ".tgz";
        var releaseManifest = new RuntimeReleaseController.UnsignedManifest(1, release, "linux", "amd64",
                "/api/runtime-artifacts/linux/amd64/" + release,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(runtime)),
                "runtime", 1, "npm-integrity-v1",
                List.of(new RuntimeReleaseController.ComponentDigest("runtime", "b".repeat(64))));
        var pkg = json.createObjectNode().put("name", packageName).put("version", release);
        pkg.set("autowonderManifest", json.valueToTree(releaseManifest));
        byte[] archive = packFiles(Map.of("package/package.json", json.writeValueAsBytes(pkg),
                "package/runtime.tar.gz", runtime));
        var releaseMetadata = json.createObjectNode().put("name", packageName).put("version", release);
        releaseMetadata.set("autowonderManifest", json.valueToTree(releaseManifest));
        releaseMetadata.putObject("dist").put("tarball", tarballUrl).put("integrity",
                "sha512-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(archive)));
        var responses = new HashMap<URI, byte[]>();
        responses.put(URI.create(metadataUrl), json.writeValueAsBytes(releaseMetadata));
        responses.put(URI.create(tarballUrl), archive);
        List<URI> requested = new ArrayList<>();
        var subject = new NpmRuntimeReleaseReader("", "", "", uri -> {
            requested.add(uri);
            byte[] bytes = responses.get(uri);
            if (bytes == null) throw new IOException("unexpected request: " + uri);
            return new ByteArrayInputStream(bytes);
        });
        var controller = new RuntimeReleaseController("", "", subject);
        var fetched = controller.byRelease(release, "linux", "amd64");
        assertEquals(releaseManifest.releaseKey(), fetched.releaseKey());
        assertEquals("npm-integrity-v1", fetched.keyId());
        assertEquals("amd64", fetched.arch());
        assertEquals(fetched, controller.exact(release, releaseManifest.digest(), "linux", "amd64"));
        try (var artifact = subject.artifact(release, "linux", "amd64")) {
            assertArrayEquals(runtime, Files.readAllBytes(artifact.path()));
        }
        assertEquals(List.of(URI.create(metadataUrl), URI.create(metadataUrl), URI.create(metadataUrl),
                URI.create(tarballUrl)), requested);
    }

    @Test void verifiesExplicitLocalNpmArchiveWithoutConsultingOrChangingRegistry() throws Exception {
        var archive = registryArchive(registryManifest());
        try (var local = reader.verifyLocalPackage(archive, version, "linux", "arm64")) {
            assertEquals(manifest.digest(), local.manifest().digest());
            assertArrayEquals(runtime, Files.readAllBytes(local.artifact().path()));
            assertTrue(requested.isEmpty());
        }
        assertThrows(IllegalArgumentException.class,
                () -> reader.verifyLocalPackage(archive, version, "darwin", "arm64"));
        assertThrows(IllegalArgumentException.class,
                () -> reader.verifyLocalPackage(archive, "0.9.9", "linux", "arm64"));
        var altered = new RuntimeReleaseController.UnsignedManifest(1, version, "linux", "arm64",
                registryManifest().artifactURL(), "c".repeat(64), "runtime", 1, "npm-integrity-v1", manifest.components());
        assertThrows(IllegalArgumentException.class,
                () -> reader.verifyLocalPackage(registryArchive(altered), version, "linux", "arm64"));
        assertThrows(IllegalArgumentException.class, () -> reader.verifyLocalPackage(
                packFiles(Map.of("package/runtime.tar.gz", runtime)), version, "linux", "arm64"));
        assertTrue(requested.isEmpty(), "explicit uploads must never consult an ambient registry");
    }

    @Test void registryTrustRejectsMissingIntegrityBakedMismatchAndSignedDowngrades() throws Exception {
        byte[] archive=registryArchive(registryManifest());publishRegistryRelease(archive);
        var subject=new NpmRuntimeReleaseReader(registry,"","",uri->new ByteArrayInputStream(responses.get(uri)));
        var original=metadata.deepCopy();
        for(String integrity:List.of("","sha256-"+"a".repeat(64),"sha512-YQ==","sha512-***","sha512-"+Base64.getEncoder().encodeToString(new byte[64])+" sha512-YQ==")) {
            metadata=original.deepCopy();((ObjectNode)metadata.get("dist")).put("integrity",integrity);publishMetadata();
            assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"),integrity);
        }
        metadata=original.deepCopy();((ObjectNode)metadata.get("autowonderManifest")).put("signature","signed");publishMetadata();
        assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"));
        metadata=original.deepCopy();((ObjectNode)metadata.get("autowonderManifest")).putNull("signature");publishMetadata();
        assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"));
        metadata=original.deepCopy();((ObjectNode)metadata.get("dist")).remove("integrity");publishMetadata();
        assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"));
        metadata=original.deepCopy();((ObjectNode)metadata.get("autowonderManifest")).put("keyId","legacy-key");publishMetadata();
        assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"));
        var altered=new RuntimeReleaseController.UnsignedManifest(1,version,"linux","arm64",registryManifest().artifactURL(),"c".repeat(64),"runtime",1,"npm-integrity-v1",manifest.components());
        metadata=original.deepCopy();publishRegistryRelease(registryArchive(altered));
        assertThrows(IllegalArgumentException.class,()->subject.artifact(version,"linux","arm64"));
        publishRegistryRelease(packFiles(Map.of("package/runtime.tar.gz",runtime)));
        assertThrows(IllegalArgumentException.class,()->subject.artifact(version,"linux","arm64"));
        metadata=original.deepCopy();metadata.set("autowonderManifest",json.valueToTree(manifest));publishMetadata();
        assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"));
    }

    @Test void registryManifestRejectsMalformedFieldTypesAndNullComponents() throws Exception {
        publishRegistryRelease(registryArchive(registryManifest()));var original=metadata.deepCopy();
        var subject=new NpmRuntimeReleaseReader(registry,"","",uri->new ByteArrayInputStream(responses.get(uri)));
        for(String field:List.of("schema","bootstrapABI")) {
            metadata=original.deepCopy();((ObjectNode)metadata.get("autowonderManifest")).put(field,"1");publishMetadata();
            assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"),field);
        }
        metadata=original.deepCopy();((ObjectNode)metadata.get("autowonderManifest")).putArray("components").addNull();publishMetadata();
        assertThrows(IllegalArgumentException.class,()->subject.byRelease(version,"linux","arm64"));
    }

    static byte[] packFiles(Map<String,byte[]> files) throws IOException {
        var output=new ByteArrayOutputStream();
        try(var tar=new TarArchiveOutputStream(new GZIPOutputStream(output))) {
            for(var file:files.entrySet()) {var entry=new TarArchiveEntry(file.getKey());entry.setSize(file.getValue().length);
                tar.putArchiveEntry(entry);tar.write(file.getValue());tar.closeArchiveEntry();}
        }
        return output.toByteArray();
    }

    @Test void relativeRouteMustMatchExactlyAndAbsoluteLegacyRequiresConfiguredGateway() throws Exception {
        var noGateway = new NpmRuntimeReleaseReader(registry, "", publicKey.toString(),
                uri -> new ByteArrayInputStream(responses.get(uri)));
        assertThrows(IllegalArgumentException.class, () -> noGateway.byRelease(version, "linux", "arm64"));
        for (String url : List.of("/api/runtime-artifacts/linux/amd64/" + version,
                "/api/runtime-artifacts/linux/arm64/0.4.1", "/api/runtime-artifacts/linux/arm64/" + version + "/",
                "/api/runtime-artifacts/linux/arm64/" + version + "?url=x",
                "/api/runtime-artifacts/linux/arm64/" + version + "#x",
                "//evil.example/api/runtime-artifacts/linux/arm64/" + version,
                "/api/runtime-artifacts/linux/arm64/%30.4.0", "/api/runtime-artifacts/linux/arm64/../0.4.0")) {
            var altered = json.valueToTree(manifest);
            ((ObjectNode) altered).put("artifactURL", url);
            metadata.set("autowonderManifest", altered); publishMetadata();
            assertThrows(IllegalArgumentException.class, () -> noGateway.byRelease(version, "linux", "arm64"), url);
        }
    }

    @Test void rejectsTagsRangesTraversalAndPlatformAliasesBeforeAnyNetworkAccess() {
        for (String release : List.of("latest", "next", "^0.4.0", "v0.4.0", "0.4", "../0.4.0", "0.4.0?url=x", "01.4.0"))
            assertThrows(IllegalArgumentException.class, () -> reader.byRelease(release, "linux", "arm64"), release);
        assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "macos", "arm64"));
        assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "linux", "x64"));
        assertTrue(requested.isEmpty());
    }

    @Test void rejectsMetadataIdentitySignatureSchemaAndGatewaySubstitution() throws Exception {
        var original = metadata.deepCopy();
        for (String field : List.of("name", "version")) {
            metadata = original.deepCopy().put(field, "wrong"); publishMetadata();
            assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "linux", "arm64"));
        }
        for (String field : List.of("schema", "bootstrapABI")) {
            metadata = original.deepCopy(); ((ObjectNode) metadata.get("autowonderManifest")).put(field, 2); publishMetadata();
            assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "linux", "arm64"));
        }
        for (String url : List.of("https://evil.example/archive", gateway + "/api/runtime-artifacts/linux/amd64/" + version,
                gateway + "/api/runtime-artifacts/linux/arm64/" + version + "?url=https://evil.example")) {
            metadata = original.deepCopy(); metadata.set("autowonderManifest", json.valueToTree(signed(url, keys))); publishMetadata();
            assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "linux", "arm64"));
        }
        metadata = original.deepCopy();
        metadata.set("autowonderManifest", json.valueToTree(signed(manifest.artifactURL(), KeyPairGenerator.getInstance("Ed25519").generateKeyPair())));
        publishMetadata();
        assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "linux", "arm64"));
    }

    @Test void servesVerifiedInnerBytesAndDeletesTemporaryFile() throws Exception {
        Path downloaded;
        try (var artifact = reader.artifact(version, "linux", "arm64")) {
            downloaded = artifact.path();
            assertArrayEquals(runtime, Files.readAllBytes(downloaded));
        }
        assertFalse(Files.exists(downloaded));
        assertEquals(List.of(metadataURL(), tarball()), requested);
    }

    @Test void rejectsUntrustedTarballURLsWithoutFetchingThem() throws Exception {
        for (String url : List.of("http://127.0.0.1/private", "https://evil.example/archive", registry + "/other.tgz",
                tarball() + "?url=x", "https://user:pass@registry.npmjs.org/archive")) {
            ((ObjectNode) metadata.get("dist")).put("tarball", url); publishMetadata(); requested.clear();
            assertThrows(IllegalArgumentException.class, () -> reader.artifact(version, "linux", "arm64"));
            assertEquals(List.of(metadataURL()), requested);
        }
    }

    @Test void rejectsCorruptMissingDuplicateAndLinkedInnerArchives() throws Exception {
        for (byte[] archive : List.of(pack(List.of("package/runtime.tar.gz"), new byte[]{1}, false),
                pack(List.of("package/other"), runtime, false),
                pack(List.of("package/runtime.tar.gz", "package/runtime.tar.gz"), runtime, false),
                pack(List.of("package/runtime.tar.gz"), runtime, true))) {
            responses.put(tarball(), archive);
            assertThrows(IllegalArgumentException.class, () -> reader.artifact(version, "linux", "arm64"));
        }
    }

    @Test void enforcesHttpsConfigurationAndMetadataBound() {
        assertThrows(IllegalArgumentException.class, () -> new NpmRuntimeReleaseReader("http://registry.example", gateway, publicKey.toString()));
        assertThrows(IllegalArgumentException.class, () -> new NpmRuntimeReleaseReader(registry, "http://platform.example", publicKey.toString()));
        responses.put(metadataURL(), new byte[1024 * 1024 + 1]);
        assertThrows(IllegalArgumentException.class, () -> reader.byRelease(version, "linux", "arm64"));
    }

    static byte[] pack(List<String> names, byte[] bytes, boolean link) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var tar = new TarArchiveOutputStream(new GZIPOutputStream(output))) {
            for (String name : names) {
                var entry = link ? new TarArchiveEntry(name, TarConstants.LF_SYMLINK) : new TarArchiveEntry(name);
                if (link) entry.setLinkName("/etc/passwd"); else entry.setSize(bytes.length);
                tar.putArchiveEntry(entry); if (!link) tar.write(bytes); tar.closeArchiveEntry();
            }
        }
        return output.toByteArray();
    }
}
