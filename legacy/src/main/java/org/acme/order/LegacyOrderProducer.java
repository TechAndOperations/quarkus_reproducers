package org.acme.order;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.jms.*;

@ApplicationScoped
public class LegacyOrderProducer {

    @Inject
    ConnectionFactory connectionFactory;

    public void sendOrder(final String orderType) {
        try (final JMSContext context = connectionFactory.createContext()) {
            final JMSProducer producer = context.createProducer();
            final Queue myQueue = context.createQueue("orders");
            final TextMessage textMessage = context.createTextMessage("an order payload");
            textMessage.setStringProperty("orderType", orderType);
            producer.send(myQueue, textMessage);
        } catch (final JMSException exception) {
            throw new RuntimeException(exception);
        }
    }
}
