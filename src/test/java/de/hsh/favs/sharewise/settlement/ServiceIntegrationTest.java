package de.hsh.favs.sharewise.settlement;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * The whole service on a real Postgres and RabbitMQ, with a {@link MutableClock} and
 * {@link TestTokens}, and the {@link Scenario} to set up state. All integration tests
 * share this one context.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
// the deadline job would run beside tests that move the clock; they call it themselves
@SpringBootTest(properties = "sharewise.settlement.check-deadline-interval=1h")
@AutoConfigureMockMvc
@Import({ Containers.class, TestClockConfig.class, TestTokens.class, Scenario.class })
public @interface ServiceIntegrationTest {

}
