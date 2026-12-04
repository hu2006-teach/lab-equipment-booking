package edu.lab.booking;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

@Configuration
public class SecurityConfiguration {
    private static final String AUTH_SELECT="SELECT u.id,u.username,u.password_hash,u.enabled,COALESCE(p.role,CASE WHEN u.role='ADMIN' THEN 'ADMIN' ELSE 'STUDENT' END) AS effective_role,COALESCE(s.credential_version,0) AS credential_version FROM app_user u LEFT JOIN user_profile p ON p.user_id=u.id LEFT JOIN account_security s ON s.user_id=u.id";
    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    UserDetailsService userDetailsService(JdbcTemplate jdbc) {
        return username -> jdbc.query(
            AUTH_SELECT+" WHERE u.username = ?",
            (rs, row) -> new DatabaseUser(rs.getLong("id"),rs.getLong("credential_version"),rs.getString("username"),rs.getString("password_hash"),rs.getBoolean("enabled"),rs.getString("effective_role")), username)
            .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    /** Marker distinguishes credentials established by this application from non-session test identities. */
    static final class DatabaseUser extends User {
        private static final long serialVersionUID = 1L;
        private final long id;
        private final long version;
        long id(){return id;}
        long version(){return version;}
        DatabaseUser(long id,long version,String username,String password,boolean enabled,String role) {
            super(username,password,enabled,true,true,true,AuthorityUtils.createAuthorityList(
                role.equals("ADMIN")?new String[]{"ROLE_ADMIN"}:
                role.equals("TEACHER")?new String[]{"ROLE_USER","ROLE_TEACHER"}:new String[]{"ROLE_USER","ROLE_STUDENT"}));
            this.id=id;this.version=version;
        }
    }

    /** Refresh actual session privileges on every request so revocation never waits for logout. */
    static final class AccountRefreshFilter extends OncePerRequestFilter {
        private final JdbcTemplate jdbc;
        AccountRefreshFilter(JdbcTemplate jdbc){this.jdbc=jdbc;}
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
                throws ServletException,IOException {
            var context=SecurityContextHolder.getContext();
            var auth=context.getAuthentication();
            if(auth!=null&&auth.getPrincipal() instanceof DatabaseUser original){
                try{
                    var current=jdbc.query(AUTH_SELECT+" WHERE u.id=?",(rs,n)->new DatabaseUser(rs.getLong("id"),rs.getLong("credential_version"),rs.getString("username"),rs.getString("password_hash"),rs.getBoolean("enabled"),rs.getString("effective_role")),original.id()).stream().findFirst()
                        .orElseThrow(()->new UsernameNotFoundException("Account not found"));
                    if(!current.isEnabled()||current.version()!=original.version())throw new UsernameNotFoundException("Account disabled or credentials changed");
                    String path=request.getRequestURI().substring(request.getContextPath().length());
                    if (!java.util.Set.of("/api/auth/me","/api/auth/csrf","/api/auth/logout","/api/auth/recover").contains(path)
                        && jdbc.queryForObject("SELECT COUNT(*) FROM lab_membership WHERE user_id=? AND state<>'APPROVED'",Long.class,current.id())>0) {
                        response.setStatus(403);
                        return;
                    }
                    var refreshed=UsernamePasswordAuthenticationToken.authenticated(current,null,current.getAuthorities());
                    refreshed.setDetails(auth.getDetails());
                    context.setAuthentication(refreshed);
                }catch(UsernameNotFoundException error){
                    SecurityContextHolder.clearContext();
                    var session=request.getSession(false);if(session!=null)session.invalidate();
                    response.setStatus(401);return;
                }
            }
            chain.doFilter(request,response);
        }
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,JdbcTemplate jdbc) throws Exception {
        // Keep CSRF protection for cookie sessions. The Vue client fetches a token before each write.
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/health", "/api/auth/csrf", "/api/auth/login", "/api/auth/register", "/api/auth/recover").permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/teacher/**").hasAnyRole("TEACHER","ADMIN")
                .anyRequest().authenticated())
            .addFilterBefore(new AccountRefreshFilter(jdbc),AuthorizationFilter.class)
            .formLogin(form -> form.loginProcessingUrl("/api/auth/login")
                .successHandler((request, response, authentication) -> response.setStatus(204))
                .failureHandler((request, response, exception) -> response.setStatus(401)))
            .logout(logout -> logout.logoutUrl("/api/auth/logout")
                .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, exception) -> response.setStatus(401))
                .accessDeniedHandler((request, response, exception) -> response.setStatus(403)));
        return http.build();
    }
}
