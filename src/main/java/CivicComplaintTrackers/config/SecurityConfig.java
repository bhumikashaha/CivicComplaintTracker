package CivicComplaintTrackers.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import CivicComplaintTrackers.service.CustomUserDetailsService;

/**
 * 3 portal filter chains (admin, officer, citizen) + 1 public chain.
 * Also serves uploaded photos from /uploads/** and maps the /access-denied page.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig implements WebMvcConfigurer {

    private static final String PORTAL_MISMATCH = "Invalid credentials for this login portal";

    private final CustomUserDetailsService userDetailsService;
    private final String uploadDir;

    public SecurityConfig(CustomUserDetailsService userDetailsService,
                          @Value("${app.upload-dir:uploads}") String uploadDir) {
        this.userDetailsService = userDetailsService;
        this.uploadDir = uploadDir;
    }

    @Bean
    public static PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // ------------------------------------------------------------------ filter chains

    @Bean
    @Order(1)
    public SecurityFilterChain adminSecurity(HttpSecurity http) throws Exception {
        return portalChain(http, "admin", "ADMIN",
                "/admin/login", "/admin/css/**", "/admin/js/**");
    }

    @Bean
    @Order(2)
    public SecurityFilterChain officerSecurity(HttpSecurity http) throws Exception {
        return portalChain(http, "officer", "OFFICER",
                "/officer/login", "/officer/css/**", "/officer/js/**");
    }

    @Bean
    @Order(3)
    public SecurityFilterChain citizenSecurity(HttpSecurity http) throws Exception {
        return portalChain(http, "citizen", "CITIZEN",
                "/citizen/login", "/citizen/register", "/citizen/css/**", "/citizen/js/**");
    }

    /** Everything else (landing page, tracking, uploads, error pages) is public. CSRF stays enabled. */
    @Bean
    @Order(4)
    public SecurityFilterChain publicSecurity(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    private SecurityFilterChain portalChain(HttpSecurity http, String portal, String role,
                                            String... publicPaths) throws Exception {
        String base = "/" + portal;
        http
                .securityMatcher(base + "/**")
                .authenticationManager(portalAuthenticationManager(role))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(publicPaths).permitAll()
                        .anyRequest().hasRole(role))
                .formLogin(form -> form
                        .loginPage(base + "/login")
                        .loginProcessingUrl(base + "/login")
                        .defaultSuccessUrl(base + "/dashboard", true)
                        .failureHandler(failureHandler(base + "/login?error")))
                .logout(logout -> logout
                        .logoutUrl(base + "/logout")
                        .logoutSuccessUrl(base + "/login?logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                .exceptionHandling(ex -> ex.accessDeniedPage("/access-denied"));
        return http.build();
    }

    /**
     * Each portal has its own AuthenticationManager (no parent), which rejects valid credentials of a
     * different role with "Invalid credentials for this login portal". Nobody is half logged in.
     */
    private AuthenticationManager portalAuthenticationManager(String role) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider() {
            @Override
            protected void additionalAuthenticationChecks(UserDetails userDetails,
                                                          UsernamePasswordAuthenticationToken authentication)
                    throws AuthenticationException {
                super.additionalAuthenticationChecks(userDetails, authentication);
                boolean allowed = userDetails.getAuthorities().stream()
                        .anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
                if (!allowed) {
                    throw new BadCredentialsException(PORTAL_MISMATCH);
                }
            }
        };
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return new ProviderManager(provider);
    }

    /** Stores a friendly message in the session as "loginError" (shown by the login page) and redirects. */
    private AuthenticationFailureHandler failureHandler(String redirectUrl) {
        return (request, response, exception) -> {
            String message;
            if (exception instanceof DisabledException) {
                message = "Your account is disabled";
            } else if (PORTAL_MISMATCH.equals(exception.getMessage())) {
                message = PORTAL_MISMATCH;
            } else {
                message = "Invalid username or password";
            }
            request.getSession().setAttribute("loginError", message);
            response.sendRedirect(request.getContextPath() + redirectUrl);
        };
    }

    // ------------------------------------------------------------------ MVC: uploads and 403 page

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path path = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(path);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create upload directory " + path, e);
        }
        String location = path.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/uploads/**").addResourceLocations(location);
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/access-denied").setViewName("access-denied");
    }
}