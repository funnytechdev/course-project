package edu.cvmatch.config;

import edu.cvmatch.auth.AuthInterceptor;
import edu.cvmatch.auth.AuthenticatedUserResolver;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final AuthenticatedUserResolver authenticatedUserResolver;

    public WebConfig(AuthInterceptor authInterceptor, AuthenticatedUserResolver authenticatedUserResolver) {
        this.authInterceptor = authInterceptor;
        this.authenticatedUserResolver = authenticatedUserResolver;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // Everything under /api/v1 is protected except the login itself.
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns("/api/v1/auth/login");
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(authenticatedUserResolver);
    }

    // Servlet filters handle preflight before MVC's session interceptor.
    @Bean
    CorsFilter apiCors(@Value("${cvmatch.cors-origins}") String origins) {
        var allowed = Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        for (String origin : allowed) {
            if (!CvMatchProperties.isOrigin(URI.create(origin))) {
                throw new IllegalArgumentException("CORS_ORIGINS requires exact HTTP(S) origins");
            }
        }
        var config = new CorsConfiguration();
        config.setAllowedOrigins(allowed);
        config.setAllowCredentials(true);
        config.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        config.setAllowedHeaders(List.of("Accept", "Content-Type", "X-Correlation-Id", "X-Request-ID"));
        config.setExposedHeaders(List.of("X-Correlation-Id", "X-Request-ID", "X-Score-Failure", "Retry-After"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return new CorsFilter(source);
    }
}
