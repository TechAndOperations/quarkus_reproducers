package org.acme.order;

import io.quarkiverse.ironjacamar.ResourceEndpoint;
import io.quarkiverse.jms.JmsListener;
import io.quarkiverse.jms.JmsListenerErrorHandler;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.jms.JMSContext;
import jakarta.jms.Message;

import java.util.Objects;

@ResourceEndpoint
@ApplicationScoped
public class NewAPIOrderConsumer implements JmsListenerErrorHandler {

    private Message receivedMessage;

//     @JmsListener("specorders") // KO
    @JmsListener(value = "orders", selector = "orderType='myType'") // OK
//    @JmsListener("orders") // KO
    public void onMessage(final Message message) {
        this.receivedMessage = Objects.requireNonNull(message);
    }

    public Message receivedMessage() {
        return this.receivedMessage;
    }

    @Override
    public void handleError(final JMSContext context, final Message message, final String destination, final Throwable error) {
        Log.error(error.getMessage(), error);
    }
}
