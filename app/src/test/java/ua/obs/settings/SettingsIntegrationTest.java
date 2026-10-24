package ua.obs.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.NettyChannelBuilder;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import ua.obs.settings.api.v1.*;
import ua.obs.settings.client.EvaluationContext;
import ua.obs.settings.client.SettingsClient;

/** Real PostgreSQL, migrations and mTLS: backoffice changes values, a reader workload sees them in its snapshot. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SettingsIntegrationTest {
    private static final String BACKOFFICE = "spiffe://obs.test/backoffice-service";
    private static final String READER = "spiffe://obs.test/auth-service";
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
    static final TlsTestMaterial tls;
    static {
        try { tls = new TlsTestMaterial(); postgres.start(); }
        catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }

    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", postgres::getJdbcUrl);
        p.add("spring.datasource.username", postgres::getUsername);
        p.add("spring.datasource.password", postgres::getPassword);
        p.add("spring.grpc.server.port", () -> 0);
        p.add("spring.ssl.bundle.pem.grpc-server.keystore.certificate", () -> tls.authorized.certificate().toString());
        p.add("spring.ssl.bundle.pem.grpc-server.keystore.private-key", () -> tls.authorized.key().toString());
        p.add("spring.ssl.bundle.pem.grpc-server.truststore.certificate", () -> tls.caCertificate.toString());
        p.add("settings.grpc.administrators", () -> BACKOFFICE);
        p.add("settings.grpc.readers", () -> READER);
        p.add("settings.outbox.relay-enabled", () -> false);
        p.add("settings.expiry.enabled", () -> false);
    }

    @Autowired GrpcServerLifecycle server;
    @Autowired JdbcTemplate jdbc;
    static ManagedChannel admin;
    static ManagedChannel reader;
    static ManagedChannel stranger;

    @AfterAll static void close() {
        for (var channel : new ManagedChannel[] {admin, reader, stranger}) if (channel != null) channel.shutdownNow();
    }

    ManagedChannel channel(TlsTestMaterial.Leaf leaf) throws Exception {
        return NettyChannelBuilder.forAddress("localhost", server.getPort())
                .sslContext(GrpcSslContexts.forClient().trustManager(tls.caCertificate.toFile())
                        .keyManager(leaf.certificate().toFile(), leaf.key().toFile()).build()).build();
    }

    SettingsAdminServiceGrpc.SettingsAdminServiceBlockingStub adminStub() throws Exception {
        if (admin == null) admin = channel(tls.authorized);
        return SettingsAdminServiceGrpc.newBlockingStub(admin).withDeadlineAfter(10, TimeUnit.SECONDS);
    }

    static EmployeeActor actor(UUID id, String... roles) {
        return EmployeeActor.newBuilder().setEmployeeId(id.toString()).addAllRoles(List.of(roles)).setIpAddress("192.0.2.10").build();
    }

    @Test void passwordPolicyNeedsFourEyesAndReachesConsumers() throws Exception {
        var author = actor(UUID.randomUUID(), "ADMIN");
        var officer = actor(UUID.randomUUID(), "SECURITY");
        var proposed = adminStub().proposeChange(ProposeChangeRequest.newBuilder().setActor(author).setIdempotencyKey("pw-1")
                .setReason("SEC-101 password policy").addItems(ChangeItem.newBuilder().setKey("auth.password.min-length")
                        .setScope(Scope.newBuilder().setType(ScopeType.SCOPE_TYPE_GLOBAL))
                        .setOperation(ChangeOperation.CHANGE_OPERATION_SET).setValue(SettingValue.newBuilder().setIntValue(14))).build());
        assertThat(proposed.getStatus()).isEqualTo(ChangeStatus.CHANGE_STATUS_PENDING_APPROVAL);

        assertThatThrownBy(() -> adminStub().approveChange(DecideChangeRequest.newBuilder().setActor(author)
                .setChangeId(proposed.getChangeId()).build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));

        var applied = adminStub().approveChange(DecideChangeRequest.newBuilder().setActor(officer).setChangeId(proposed.getChangeId()).build());
        assertThat(applied.getStatus()).isEqualTo(ChangeStatus.CHANGE_STATUS_APPLIED);

        reader = channel(tls.reader);
        try (var client = new SettingsClient(reader, java.util.Set.of("auth"), java.time.Duration.ofMinutes(5), java.time.Duration.ofSeconds(5))) {
            assertThat(client.refresh()).isTrue();
            assertThat(client.current().version()).isEqualTo(applied.getAppliedVersion());
            assertThat(client.current().getLong("auth.password.min-length", EvaluationContext.GLOBAL)).isEqualTo(14);
            assertThat(client.current().getBoolean("auth.password.require-digit", EvaluationContext.GLOBAL)).isTrue();
        }

        var history = adminStub().getSettingHistory(GetSettingHistoryRequest.newBuilder().setActor(officer).setKey("auth.password.min-length").build());
        assertThat(history.getEntriesList()).hasSize(1);
        assertThat(history.getEntries(0).hasOldValue()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM settings.outbox WHERE topic='obs.settings.changes.v1'", Long.class)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM settings.setting_history")).hasMessageContaining("append-only");
    }

    @Test void featureFlagsApplyImmediatelyAndUnknownWorkloadsAreRefused() throws Exception {
        var manager = actor(UUID.randomUUID(), "MANAGER");
        var change = adminStub().proposeChange(ProposeChangeRequest.newBuilder().setActor(manager).setIdempotencyKey("flag-1")
                .setReason("PAY-7 pilot").addItems(ChangeItem.newBuilder().setKey("payments.instant.enabled")
                        .setScope(Scope.newBuilder().setType(ScopeType.SCOPE_TYPE_GLOBAL)).setOperation(ChangeOperation.CHANGE_OPERATION_SET)
                        .setValue(SettingValue.newBuilder().setFlagValue(FeatureFlagRule.newBuilder().setEnabled(true).setRolloutPercent(20))))
                .build());
        assertThat(change.getStatus()).isEqualTo(ChangeStatus.CHANGE_STATUS_APPLIED);
        assertThat(change.getRequiresApproval()).isFalse();

        stranger = channel(tls.denied);
        assertThatThrownBy(() -> SettingsQueryServiceGrpc.newBlockingStub(stranger)
                .getSnapshot(GetSnapshotRequest.newBuilder().addNamespaces("payments").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
        // The reader workload is not an administrator.
        var readerChannel = channel(tls.reader);
        try {
            assertThatThrownBy(() -> SettingsAdminServiceGrpc.newBlockingStub(readerChannel)
                    .listSettings(ListSettingsRequest.newBuilder().setActor(manager).build()))
                    .isInstanceOfSatisfying(StatusRuntimeException.class, e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
        } finally {
            readerChannel.shutdownNow();
        }
    }
}
