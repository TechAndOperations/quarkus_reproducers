package org.acme.order;

import io.quarkiverse.jms.JmsClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.jms.JMSException;
import jakarta.jms.TextMessage;

@ApplicationScoped
public class NewAPIOrderProducer {

    @Inject
    JmsClient jmsClient;

    public void sendOrder(final String orderType) {
        jmsClient.queue("orders").send(jmsContext -> {
            try {
                final TextMessage textMessage = jmsContext.createTextMessage("an order payload");
                textMessage.setStringProperty("orderType", orderType);
                return textMessage;
            } catch (final JMSException exception) {
                throw new RuntimeException(exception);
            }
        });
    }
}
