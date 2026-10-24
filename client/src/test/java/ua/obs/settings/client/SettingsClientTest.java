package ua.obs.settings.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ua.obs.settings.api.v1.*;

class SettingsClientTest {
    final AtomicBoolean down = new AtomicBoolean();
    final AtomicLong version = new AtomicLong(1);
    Server server;

    @AfterEach void stop() { if (server != null) server.shutdownNow(); }

    SettingsClient client() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor().addService(new SettingsQueryServiceGrpc.SettingsQueryServiceImplBase() {
            @Override public void getSnapshot(GetSnapshotRequest request, StreamObserver<GetSnapshotResponse> observer) {
                if (down.get()) { observer.onError(Status.UNAVAILABLE.asRuntimeException()); return; }
                long current = version.get();
                var response = GetSnapshotResponse.newBuilder().setVersion(current);
                if (request.getKnownVersion() == current) response.setNotModified(true);
                else response.addEntries(SnapshotEntry.newBuilder().setKey("mfa.otp.length").setType(SettingType.SETTING_TYPE_INTEGER)
                        .setDefaultValue(SettingValue.newBuilder().setIntValue(5 + current)));
                observer.onNext(response.build());
                observer.onCompleted();
            }
        }).build().start();
        return new SettingsClient(InProcessChannelBuilder.forName(name).directExecutor().build(), Set.of("mfa"),
                Duration.ofMinutes(1), Duration.ofSeconds(2));
    }

    @Test void keepsLastGoodSnapshotWhileTheServiceIsDown() throws Exception {
        try (var client = client()) {
            down.set(true);
            assertThat(client.refresh()).isFalse();
            assertThatThrownBy(client::current).isInstanceOf(IllegalStateException.class);
            down.set(false);
            assertThat(client.refresh()).isTrue();
            assertThat(client.current().getLong("mfa.otp.length", EvaluationContext.GLOBAL)).isEqualTo(6);

            down.set(true);
            version.set(2);
            assertThat(client.refresh()).isFalse();
            assertThat(client.current().version()).isEqualTo(1);
            down.set(false);
            assertThat(client.refresh()).isTrue();
            assertThat(client.current().getLong("mfa.otp.length", EvaluationContext.GLOBAL)).isEqualTo(7);
            // Unchanged configuration keeps the same snapshot object.
            var held = client.current();
            client.refresh();
            assertThat(client.current()).isSameAs(held);
        }
    }
}
