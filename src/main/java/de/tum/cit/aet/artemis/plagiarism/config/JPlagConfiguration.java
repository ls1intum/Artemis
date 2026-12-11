package de.tum.cit.aet.artemis.plagiarism.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import de.tum.cit.aet.jplag.JplagBroker;

@Lazy
@Configuration(proxyBeanMethods = false)
@Conditional(PlagiarismEnabled.class)
public class JPlagConfiguration {

    @Bean
    JplagBroker jplagBroker(@Value("${artemis.jplag.broker-url}") String brokerUrl, @Value("${artemis.jplag.username}") String username,
            @Value("${artemis.jplag.password}") String password, @Value("${artemis.jplag.timeout}") Duration timeout) {
        return new JplagBroker(brokerUrl, username, password, timeout);
    }
}
