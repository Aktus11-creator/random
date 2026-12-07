package dev.aktus.coresmp;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Downloads the JDBC drivers and HikariCP when the server starts, so they are not shaded into the jar.
 * The list comes from {@code coresmp-libraries.txt}, which Gradle fills in from build.gradle.kts.
 */
@SuppressWarnings("UnstableApiUsage")
public final class CoreSMPLoader implements PluginLoader {

    @Override
    public void classloader(final PluginClasspathBuilder classpathBuilder) {
        final MavenLibraryResolver resolver = new MavenLibraryResolver();
        resolver.addRepository(new RemoteRepository.Builder(
            "central", "default", MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR).build());
        for (final String coordinates : readLibraries()) {
            resolver.addDependency(new Dependency(new DefaultArtifact(coordinates), null));
        }
        classpathBuilder.addLibrary(resolver);
    }

    private static java.util.List<String> readLibraries() {
        final java.util.List<String> out = new java.util.ArrayList<>();
        try (InputStream in = CoreSMPLoader.class.getResourceAsStream("/coresmp-libraries.txt")) {
            if (in == null) {
                throw new IllegalStateException("coresmp-libraries.txt is missing from the jar");
            }
            final BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                for (final String part : line.split(",")) {
                    if (!part.isBlank()) {
                        out.add(part.trim());
                    }
                }
            }
        } catch (final IOException e) {
            throw new IllegalStateException("Could not read coresmp-libraries.txt", e);
        }
        return out;
    }
}
