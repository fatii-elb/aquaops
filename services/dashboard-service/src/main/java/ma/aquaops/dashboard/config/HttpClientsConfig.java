package ma.aquaops.dashboard.config;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Clients HTTP vers les services lus.
 * Avec Eureka (EUREKA_ENABLED=true), le constructeur est « @LoadBalanced » : http://incidents-service est resolu
 * par le registre et la charge est repartie entre les pods. Sans Eureka, les adresses sont des URL fixes.
 */
@Configuration
public class HttpClientsConfig {

    public static final String DOWNSTREAM = "downstreamRestClientBuilder";

    @Bean(DOWNSTREAM)
    @LoadBalanced
    @ConditionalOnProperty(name = "eureka.client.enabled", havingValue = "true")
    RestClient.Builder loadBalancedBuilder(DashboardProperties props) {
        return withTimeouts(RestClient.builder(), props);
    }

    @Bean(DOWNSTREAM)
    @ConditionalOnMissingBean(name = DOWNSTREAM)
    RestClient.Builder plainBuilder(DashboardProperties props) {
        return withTimeouts(RestClient.builder(), props);
    }

    /** Appels paralleles vers les services (un fil virtuel par appel). */
    @Bean(destroyMethod = "close")
    ExecutorService dashboardExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    private static RestClient.Builder withTimeouts(RestClient.Builder builder, DashboardProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(props.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(props.readTimeoutMs()));
        return builder.requestFactory(factory);
    }
}
