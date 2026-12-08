package org.acme.order;

import io.quarkus.logging.Log;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.JMSConsumer;
import jakarta.jms.JMSContext;
import jakarta.jms.Message;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertAll;

// https://docs.quarkiverse.io/quarkus-jms/dev/migration.html#_from_jca_message_endpoints_ironjacamar
@QuarkusTest
public class NewAPIOrderTest {

    @Inject
    NewAPIOrderProducer newAPIOrderProducer;

    @Inject
    NewAPIOrderConsumer newAPIOrderConsumer;

    @Inject
    ConnectionFactory connectionFactory;

    @BeforeEach
    @AfterEach
    void tearDown() {
        try (final JMSContext context = connectionFactory.createContext(JMSContext.AUTO_ACKNOWLEDGE);
             final JMSConsumer consumer = context.createConsumer(context.createQueue("orders"))) {
            Message received;
            while ((received = consumer.receiveNoWait()) != null) {
                Log.info("purging message " + received);
            }
        }
    }

    @Test
    public void shouldProduceNextConsume() {
        // Given

        // When
        newAPIOrderProducer.sendOrder("myType");

        // Then
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                assertAll(
                        () -> assertThat(newAPIOrderConsumer.receivedMessage(), notNullValue()),
                        () -> assertThat(newAPIOrderConsumer.receivedMessage().getBody(String.class), equalTo("an order payload"))));
    }

    @Test
    public void shouldProduceNextNotConsume() throws InterruptedException {
        // Given

        // When
        newAPIOrderProducer.sendOrder("unknownType");

        // Then
        Thread.sleep(3000);
        final List<Message> unconsumedMessages = unconsumedMessages();
        assertAll(
                () -> assertThat(newAPIOrderConsumer.receivedMessage(), nullValue()),
                () -> assertThat(unconsumedMessages.size(), equalTo(1)),
                () -> assertThat(unconsumedMessages.getFirst().getBody(String.class), equalTo("an order payload")),
                () -> assertThat(unconsumedMessages.getFirst().getStringProperty("orderType"), equalTo("unknownType"))
        );
    }

    public List<Message> unconsumedMessages() {
        try (final JMSContext context = connectionFactory.createContext(JMSContext.AUTO_ACKNOWLEDGE);
             final JMSConsumer consumer = context.createConsumer(context.createQueue("orders"))) {
            Message received;
            final List<Message> messages = new ArrayList<>();
            while ((received = consumer.receiveNoWait()) != null) {
                messages.add(received);
            }
            return messages;
        }
    }
}
