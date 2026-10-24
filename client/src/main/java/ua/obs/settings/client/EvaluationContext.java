package ua.obs.settings.client;

import java.util.UUID;
import ua.obs.settings.api.v1.Channel;

/** Who a value is resolved for. Both parts are optional; an empty context sees GLOBAL values and defaults only. */
public record EvaluationContext(Channel channel, UUID clientId) {
    public static final EvaluationContext GLOBAL = new EvaluationContext(null, null);

    public static EvaluationContext of(Channel channel, UUID clientId) { return new EvaluationContext(channel, clientId); }
}
