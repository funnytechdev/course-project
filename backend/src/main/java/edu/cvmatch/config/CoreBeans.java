package edu.cvmatch.config;

import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
public class CoreBeans {

    /** BCrypt cost 10 — the same cost as the reference (bcrypt.DefaultCost). */
    public static final int BCRYPT_STRENGTH = 10;

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SecureRandom secureRandom() {
        return new SecureRandom();
    }

    @Bean
    PasswordEncoder passwordEncoder(SecureRandom random) {
        return new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, BCRYPT_STRENGTH, random);
    }
}
