package com.clinic.appointments.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.util.List;

/**
 * Serves the built single-page app from the same origin as the API.
 *
 * <p>One origin rather than two deployables: the frontend calls {@code /api/v1}
 * relatively, so sharing an origin means no CORS, no second base URL to configure,
 * and one hostname for the OAuth callback to match.
 *
 * <p>The interesting part is the fallback. React Router owns paths like
 * {@code /admin/doctors} on the client, but a hard refresh or a pasted link asks
 * the <em>server</em> for that path, and there is no such file. Unknown paths
 * therefore return {@code index.html} so the app boots and routes itself.
 *
 * <p>API, docs and probe prefixes are excluded from that fallback deliberately. A
 * mistyped endpoint must return a real 404, not two hundred kilobytes of HTML that
 * a client would then fail to parse as JSON.
 */
@Configuration
public class SpaResourceConfig implements WebMvcConfigurer {

    private static final String STATIC_ROOT = "classpath:/static/";
    private static final Resource INDEX = new ClassPathResource("static/index.html");

    /** Prefixes that must keep their own status codes rather than fall back. */
    private static final List<String> SERVER_OWNED =
            List.of("api/", "actuator/", "v3/api-docs", "swagger-ui");

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations(STATIC_ROOT)
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String resourcePath, Resource location)
                            throws IOException {

                        Resource requested = location.createRelative(resourcePath);
                        if (requested.exists() && requested.isReadable()) {
                            return requested;
                        }
                        if (SERVER_OWNED.stream().anyMatch(resourcePath::startsWith)) {
                            return null;
                        }
                        // Absent in a backend-only run, where the frontend is served
                        // by Vite. Returning null then keeps the usual 404 rather
                        // than failing on a file that was never built.
                        return INDEX.exists() ? INDEX : null;
                    }
                });
    }
}
