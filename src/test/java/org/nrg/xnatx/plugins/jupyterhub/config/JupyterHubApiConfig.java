package org.nrg.xnatx.plugins.jupyterhub.config;

import org.nrg.framework.services.ContextService;
import org.nrg.xdat.security.services.RoleHolder;
import org.nrg.xdat.security.services.UserManagementServiceI;
import org.nrg.xnat.tracking.services.EventTrackingDataHibernateService;
import org.nrg.xnatx.plugins.jupyterhub.preferences.JupyterHubPreferences;
import org.nrg.xnatx.plugins.jupyterhub.rest.JupyterHubApi;
import org.nrg.xnatx.plugins.jupyterhub.services.JupyterHubService;
import org.nrg.xnatx.plugins.jupyterhub.services.UserOptionsService;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.TestingAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@Configuration
@EnableWebMvc
@EnableWebSecurity
@Import({MockConfig.class, RestApiTestConfig.class})
public class JupyterHubApiConfig {

    @Bean
    public JupyterHubApi jupyterHubApi(final UserManagementServiceI mockUserManagementService,
                                       final RoleHolder mockRoleHolder,
                                       final JupyterHubService mockJupyterHubService,
                                       final UserOptionsService mockUserOptionsService,
                                       final EventTrackingDataHibernateService mockEventTrackingDataHibernateService,
                                       final JupyterHubPreferences mockJupyterHubPreferences) {
        return new JupyterHubApi(mockUserManagementService,
                                 mockRoleHolder,
                                 mockJupyterHubService,
                                 mockUserOptionsService,
                                 mockEventTrackingDataHibernateService,
                                 mockJupyterHubPreferences);
    }

    @Bean
    public ContextService contextService(final ApplicationContext applicationContext) {
        final ContextService contextService = new ContextService();
        contextService.setApplicationContext(applicationContext);
        return contextService;
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return new ProviderManager(new TestingAuthenticationProvider());
    }

    // SS6 removed WebSecurityConfigurerAdapter. This config only overrode configure(AuthenticationManagerBuilder),
    // so it ran the adapter's default configure(HttpSecurity) (SS 5.7.14 WebSecurityConfigurerAdapter:373-379,
    // CSRF on): declare that same chain explicitly rather than loosen it.
    @Bean
    public SecurityFilterChain securityFilterChain(final HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
            .formLogin(Customizer.withDefaults())
            .httpBasic(Customizer.withDefaults());
        return http.build();
    }
}
