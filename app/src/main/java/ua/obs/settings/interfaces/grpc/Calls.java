package ua.obs.settings.interfaces.grpc;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.function.Supplier;

/** Unary call plumbing: one response or one translated error. */
final class Calls {
    private Calls() { }

    static <T> void respond(StreamObserver<T> observer, Supplier<T> operation) {
        T result;
        try {
            if (WorkloadAuthorizationInterceptor.CALLER.get() == null)
                throw GrpcErrors.failure(Status.UNAUTHENTICATED, "WORKLOAD_REQUIRED", "Verified workload required");
            result = operation.get();
        } catch (RuntimeException ex) {
            observer.onError(GrpcErrors.translate(ex));
            return;
        }
        observer.onNext(result);
        observer.onCompleted();
    }
}
