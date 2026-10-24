package ua.obs.settings.interfaces.grpc;

import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;
import ua.obs.settings.api.v1.GetSnapshotRequest;
import ua.obs.settings.api.v1.GetSnapshotResponse;
import ua.obs.settings.api.v1.SettingsQueryServiceGrpc;
import ua.obs.settings.application.SettingsQueries;

/** Snapshot for consuming services; they poll with the version they hold and evaluate locally. */
@Service
public class SettingsQueryGrpcService extends SettingsQueryServiceGrpc.SettingsQueryServiceImplBase {
    private final SettingsQueries queries;

    public SettingsQueryGrpcService(SettingsQueries queries) { this.queries = queries; }

    @Override public void getSnapshot(GetSnapshotRequest request, StreamObserver<GetSnapshotResponse> observer) {
        Calls.respond(observer, () -> {
            var snapshot = queries.snapshot(SettingsMessages.namespaces(request.getNamespacesList()), request.getKnownVersion());
            var response = GetSnapshotResponse.newBuilder().setVersion(snapshot.version()).setNotModified(snapshot.notModified());
            snapshot.settings().forEach(s -> response.addEntries(SettingsMessages.entry(s)));
            return response.build();
        });
    }
}
