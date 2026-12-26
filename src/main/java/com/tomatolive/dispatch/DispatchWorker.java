package com.tomatolive.dispatch;

import com.tomatolive.common.OfferStatus;
import com.tomatolive.config.InfrastructureConfig;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.rider.RiderLocationStore;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Everything that runs in the background. Dispatch never happens inside an HTTP request. */
@Component
@Profile("!test")
public class DispatchWorker {

    private final DispatchService dispatch;
    private final OutboxRepository outbox;
    private final OfferRepository offers;
    private final OrderRepository orders;
    private final RiderLocationStore locations;
    private final RabbitTemplate rabbit;

    public DispatchWorker(DispatchService dispatch, OutboxRepository outbox, OfferRepository offers,
                          OrderRepository orders, RiderLocationStore locations, RabbitTemplate rabbit) {
        this.dispatch = dispatch;
        this.outbox = outbox;
        this.offers = offers;
        this.orders = orders;
        this.locations = locations;
        this.rabbit = rabbit;
    }

    /** Outbox to queue. A crash between send and save only causes a duplicate, which is harmless. */
    @Scheduled(fixedDelayString = "${tomato.outbox-interval-ms}")
    public void publishOutbox() {
        for (OutboxMessage message : outbox.findTop50ByPublishedFalseOrderByCreatedAtAsc()) {
            rabbit.convertAndSend(InfrastructureConfig.DISPATCH_QUEUE, message.getOrderId().toString());
            message.setPublished(true);
            outbox.save(message);
        }
    }

    @RabbitListener(queues = InfrastructureConfig.DISPATCH_QUEUE)
    public void onOrderReady(String orderId) {
        dispatch.dispatch(UUID.fromString(orderId));
    }

    @Scheduled(fixedDelay = 1000)
    public void expireAndRetry() {
        offers.findByStatusAndExpiresAtBefore(OfferStatus.PENDING, Instant.now())
                .forEach(offer -> dispatch.expire(offer.getId(), offer.getOrderId()));
        orders.findDueForDispatch(Instant.now()).forEach(dispatch::requeue);
    }

    @Scheduled(fixedDelay = 5000)
    public void dropOfflineRiders() {
        locations.removeStale(Instant.now());
    }
}
