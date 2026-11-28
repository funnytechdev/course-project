package edu.cvmatch.config;

import edu.cvmatch.auth.AuthInterceptor;
import edu.cvmatch.auth.AuthenticatedUserResolver;
import java.util.List;
import org.springframework.context.annotation.Configuration;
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
}
