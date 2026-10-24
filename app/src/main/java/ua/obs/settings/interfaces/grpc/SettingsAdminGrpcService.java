package ua.obs.settings.interfaces.grpc;

import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;
import ua.obs.settings.api.v1.ChangeRequest;
import ua.obs.settings.api.v1.DecideChangeRequest;
import ua.obs.settings.api.v1.GetChangeRequest;
import ua.obs.settings.api.v1.GetSettingHistoryRequest;
import ua.obs.settings.api.v1.GetSettingHistoryResponse;
import ua.obs.settings.api.v1.GetSettingRequest;
import ua.obs.settings.api.v1.ListChangesRequest;
import ua.obs.settings.api.v1.ListChangesResponse;
import ua.obs.settings.api.v1.ListSettingsRequest;
import ua.obs.settings.api.v1.ListSettingsResponse;
import ua.obs.settings.api.v1.ProposeChangeRequest;
import ua.obs.settings.api.v1.Setting;
import ua.obs.settings.api.v1.SettingsAdminServiceGrpc;
import ua.obs.settings.application.IdempotencyKey;
import ua.obs.settings.application.ManageChanges;
import ua.obs.settings.application.PageRequest;
import ua.obs.settings.application.SettingsQueries;

/** Backoffice administration. The backoffice authenticates the employee; roles in the request are its attribution. */
@Service
public class SettingsAdminGrpcService extends SettingsAdminServiceGrpc.SettingsAdminServiceImplBase {
    private final ManageChanges changes;
    private final SettingsQueries queries;

    public SettingsAdminGrpcService(ManageChanges changes, SettingsQueries queries) {
        this.changes = changes;
        this.queries = queries;
    }

    @Override public void listSettings(ListSettingsRequest request, StreamObserver<ListSettingsResponse> observer) {
        Calls.respond(observer, () -> {
            var listing = queries.list(SettingsMessages.employee(request.getActor()), SettingsMessages.namespaces(request.getNamespacesList()));
            var response = ListSettingsResponse.newBuilder().setVersion(listing.version());
            listing.settings().forEach(s -> response.addSettings(SettingsMessages.setting(s)));
            return response.build();
        });
    }

    @Override public void getSetting(GetSettingRequest request, StreamObserver<Setting> observer) {
        Calls.respond(observer, () -> SettingsMessages.setting(
                queries.get(SettingsMessages.employee(request.getActor()), SettingsMessages.key(request.getKey()))));
    }

    @Override public void getSettingHistory(GetSettingHistoryRequest request, StreamObserver<GetSettingHistoryResponse> observer) {
        Calls.respond(observer, () -> {
            var page = queries.history(SettingsMessages.employee(request.getActor()), SettingsMessages.key(request.getKey()),
                    new PageRequest(request.getPageSize(), SettingsMessages.cursor(request.getPageToken())));
            var response = GetSettingHistoryResponse.newBuilder().setNextPageToken(SettingsMessages.token(page.nextCursor()));
            page.entries().forEach(e -> response.addEntries(SettingsMessages.history(e)));
            return response.build();
        });
    }

    @Override public void proposeChange(ProposeChangeRequest request, StreamObserver<ChangeRequest> observer) {
        Calls.respond(observer, () -> SettingsMessages.change(changes.propose(SettingsMessages.employee(request.getActor()),
                new IdempotencyKey(request.getIdempotencyKey()), SettingsMessages.items(request.getItemsList()), request.getReason())));
    }

    @Override public void approveChange(DecideChangeRequest request, StreamObserver<ChangeRequest> observer) {
        Calls.respond(observer, () -> SettingsMessages.change(changes.approve(SettingsMessages.employee(request.getActor()),
                SettingsMessages.changeId(request.getChangeId()), request.getComment())));
    }

    @Override public void rejectChange(DecideChangeRequest request, StreamObserver<ChangeRequest> observer) {
        Calls.respond(observer, () -> SettingsMessages.change(changes.reject(SettingsMessages.employee(request.getActor()),
                SettingsMessages.changeId(request.getChangeId()), request.getComment())));
    }

    @Override public void cancelChange(DecideChangeRequest request, StreamObserver<ChangeRequest> observer) {
        Calls.respond(observer, () -> SettingsMessages.change(changes.cancel(SettingsMessages.employee(request.getActor()),
                SettingsMessages.changeId(request.getChangeId()), request.getComment())));
    }

    @Override public void getChange(GetChangeRequest request, StreamObserver<ChangeRequest> observer) {
        Calls.respond(observer, () -> SettingsMessages.change(
                queries.change(SettingsMessages.employee(request.getActor()), SettingsMessages.changeId(request.getChangeId()))));
    }

    @Override public void listChanges(ListChangesRequest request, StreamObserver<ListChangesResponse> observer) {
        Calls.respond(observer, () -> {
            var page = queries.changes(SettingsMessages.employee(request.getActor()), SettingsMessages.statuses(request.getStatusesList()),
                    new PageRequest(request.getPageSize(), SettingsMessages.cursor(request.getPageToken())));
            var response = ListChangesResponse.newBuilder().setNextPageToken(SettingsMessages.token(page.nextCursor()));
            page.changes().forEach(c -> response.addChanges(SettingsMessages.change(c)));
            return response.build();
        });
    }
}
