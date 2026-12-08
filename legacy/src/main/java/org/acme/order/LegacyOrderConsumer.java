package org.acme.order;

import io.quarkiverse.ironjacamar.ResourceEndpoint;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;

import java.util.Objects;

@ResourceEndpoint(activationSpecConfigKey = "specorders")
@ApplicationScoped
public class LegacyOrderConsumer implements MessageListener {

    private Message receivedMessage;

    @Override
    public void onMessage(final Message message) {
        this.receivedMessage = Objects.requireNonNull(message);
    }

    public Message receivedMessage() {
        return this.receivedMessage;
    }
}
