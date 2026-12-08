package com.example.marketplace_backend;

import java.util.Set;
import org.springframework.context.*;

/** Runs before Hibernate/DataSource initialization, not merely before DELETE in @BeforeEach. */
public class IsolatedDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override public void initialize(ConfigurableApplicationContext context) {
        var env=context.getEnvironment();
        validate(env.getRequiredProperty("test.database.expected"),env.getRequiredProperty("spring.datasource.url"),
                env.getProperty("spring.jpa.hibernate.ddl-auto","none"));
    }
    static void validate(String expected,String url,String ddl){
        if(!Set.of("round1_test","round2_test","private_message_test","round3_test",
                "ai_test","ai_rate_test","ai_disabled_test","ai_real_test","round5_test").contains(expected))
            throw new IllegalStateException("Unapproved disposable test catalog");
        if(url.startsWith("jdbc:h2:mem:"+expected+";"))return;
        if(url.startsWith("jdbc:mysql://")){
            String catalog=url.substring(url.indexOf('/',"jdbc:mysql://".length())+1).split("\\?",2)[0];
            if(expected.equals(catalog)&&Set.of("none","validate").contains(ddl))return;
        }
        throw new IllegalStateException("Refusing test database or automatic MySQL DDL; use the exact isolated catalog and ddl-auto=none");
    }
}
