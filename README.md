# quarkus-maven-plugin as a build extension makes Maven 3.9 deploy every `maven-metadata.xml` twice

When `io.quarkus:quarkus-maven-plugin` is loaded as a build extension (`<extensions>true</extensions>`, which is
required for the `quarkus` packaging), every `maven-metadata.xml` of the reactor is generated, downloaded and
uploaded **twice** by `mvn deploy` with Maven 3.9.x. Artifacts (pom, jar, ...) are uploaded only once.

```
[INFO] Downloading from staging: .../repro/lib/maven-metadata.xml
[INFO] Downloading from staging: .../repro/lib/maven-metadata.xml
[INFO] Uploading to staging: .../repro/lib/maven-metadata.xml
[INFO] Uploading to staging: .../repro/lib/maven-metadata.xml
```

It affects every module of the reactor, including modules that have nothing to do with Quarkus, as soon as one module
declares the extension.

With a repository manager, the two uploads of the same file run concurrently (`aether.connector.basic.threads` is 5
by default), and builds fail sporadically with:

```
Failed to deploy metadata: Could not find metadata <groupId>:<artifactId>/maven-metadata.xml
```

`-Daether.connector.basic.threads=1 -Daether.metadataResolver.threads=1` makes the uploads sequential and removes the
failure, but every `maven-metadata.xml` is still uploaded twice.

## Cause

Since Quarkus 3.27, `io.quarkus:quarkus-bootstrap-maven-resolver` (a dependency of `quarkus-maven-plugin`) depends on
`io.quarkus:quarkus-bootstrap-maven4-resolver`. That jar has a single class but ships a Sisu index,
`META-INF/sisu/javax.inject.Named`, that lists Maven core components (4.0.1):

```
org.apache.maven.repository.internal.DefaultArtifactDescriptorReader
org.apache.maven.repository.internal.DefaultModelCacheFactory
org.apache.maven.repository.internal.DefaultModelVersionParser
org.apache.maven.repository.internal.DefaultVersionRangeResolver
org.apache.maven.repository.internal.DefaultVersionResolver
org.apache.maven.repository.internal.DefaultVersionSchemeProvider
org.apache.maven.repository.internal.PluginsMetadataGeneratorFactory
org.apache.maven.repository.internal.SnapshotMetadataGeneratorFactory
org.apache.maven.repository.internal.VersionsMetadataGeneratorFactory
org.apache.maven.repository.internal.relocation.DistributionManagementArtifactRelocationSource
org.apache.maven.repository.internal.relocation.UserPropertiesArtifactRelocationSource
org.apache.maven.repository.internal.type.DefaultTypeProvider
io.quarkus.bootstrap.resolver.maven.BootstrapArtifactTransformer
```

With Maven 3.9:

- `maven-resolver-provider` is an `exportedArtifact` of Maven core (`maven-core` `META-INF/maven/extension.xml`), so
  the `org.apache.maven:maven-resolver-provider:4.0.0-rc-5` dependency of `quarkus-bootstrap-maven4-resolver` is
  filtered out of the extension realm, and `org.apache.maven.*` is an `exportedPackage`, so the class names of the
  index resolve to the Maven 3.9 core classes.
- Maven core already registers `PluginsMetadataGeneratorFactory`, `SnapshotMetadataGeneratorFactory` and
  `VersionsMetadataGeneratorFactory` from the Sisu index of its own `maven-resolver-provider-3.9.x.jar`.
- Sisu registers them a second time from the index of the extension realm, so the deployer runs every metadata
  generator twice, and every `maven-metadata.xml` is generated and deployed twice.

## Run

The reactor has 3 modules, with no code and no Quarkus dependency:

- the parent (`pom`), with a `distributionManagement` that deploys to `target/staging-repo` (no server needed);
- `lib`: a plain `jar`;
- `app`: a plain `jar` that only declares `quarkus-maven-plugin` with `<extensions>true</extensions>` (no goal is
  executed).

With Maven 3.9 and Java 17+, run:

```sh
mvn clean deploy | grep 'Uploading to .*maven-metadata.xml' | sort | uniq -c
```

Output with the default Quarkus version (4.0.1):

```
      2 [INFO] Uploading to staging: file:.../target/staging-repo/repro/app/1.0.0-SNAPSHOT/maven-metadata.xml
      2 [INFO] Uploading to staging: file:.../target/staging-repo/repro/app/maven-metadata.xml
      2 [INFO] Uploading to staging: file:.../target/staging-repo/repro/lib/1.0.0-SNAPSHOT/maven-metadata.xml
      2 [INFO] Uploading to staging: file:.../target/staging-repo/repro/lib/maven-metadata.xml
      2 [INFO] Uploading to staging: file:.../target/staging-repo/repro/quarkus-maven-plugin-duplicate-metadata-deploy/1.0.0-SNAPSHOT/maven-metadata.xml
      2 [INFO] Uploading to staging: file:.../target/staging-repo/repro/quarkus-maven-plugin-duplicate-metadata-deploy/maven-metadata.xml
```

Results with Maven 3.9.16 and maven-deploy-plugin 3.1.4:

| Command | Uploads per `maven-metadata.xml` |
| --- | --- |
| `mvn clean deploy -Dquarkus.version=3.20.0` | 1 |
| `mvn clean deploy -Dquarkus.version=3.25.4` | 1 |
| `mvn clean deploy -Dquarkus.version=3.27.1` | **2** |
| `mvn clean deploy -Dquarkus.version=3.33.5` | **2** |
| `mvn clean deploy -Dquarkus.version=3.36.3` | **2** |
| `mvn clean deploy -Dquarkus.version=3.40.2` | **2** |
| `mvn clean deploy` (4.0.1) | **2** |
| `mvn clean deploy -DdeployAtEnd=true` (4.0.1) | **2** |
| `mvn clean deploy -Dquarkus.version=3.27.1 -Pexclude-maven4-resolver` | 1 |
| `mvn clean deploy -Dquarkus.version=3.33.5 -Pexclude-maven4-resolver` | 1 |
| `mvn clean deploy -Dquarkus.version=3.40.2 -Pexclude-maven4-resolver` | 1 |
| `mvn clean deploy -Pexclude-maven4-resolver` (4.0.1) | 1 |

The artifacts themselves (5 files: 3 poms, 2 jars) are uploaded once in every case.

## Workaround

Exclude `quarkus-bootstrap-maven4-resolver` from the plugin dependencies (profile `exclude-maven4-resolver` in
`app/pom.xml`):

```xml
<plugin>
    <groupId>io.quarkus</groupId>
    <artifactId>quarkus-maven-plugin</artifactId>
    <version>${quarkus.version}</version>
    <extensions>true</extensions>
    <dependencies>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-bootstrap-maven-resolver</artifactId>
            <version>${quarkus.version}</version>
            <exclusions>
                <exclusion>
                    <groupId>io.quarkus</groupId>
                    <artifactId>quarkus-bootstrap-maven4-resolver</artifactId>
                </exclusion>
            </exclusions>
        </dependency>
    </dependencies>
</plugin>
```
