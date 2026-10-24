package ua.obs.settings.interfaces.grpc;

import com.google.protobuf.Any;
import com.google.rpc.ErrorInfo;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import ua.obs.settings.domain.AccessDenied;
import ua.obs.settings.domain.Conflict;
import ua.obs.settings.domain.InvalidValue;
import ua.obs.settings.domain.NotFound;
import ua.obs.settings.domain.PreconditionFailed;

/** Status plus an ErrorInfo reason under domain obs.settings.v1. Messages never repeat request content. */
public final class GrpcErrors {
    private static final Logger LOG = LoggerFactory.getLogger(GrpcErrors.class);

    private GrpcErrors() { }

    public static StatusRuntimeException failure(Status status, String reason, String message) {
        var details = ErrorInfo.newBuilder().setDomain("obs.settings.v1").setReason(reason).build();
        return StatusProto.toStatusRuntimeException(com.google.rpc.Status.newBuilder()
                .setCode(status.getCode().value()).setMessage(message).addDetails(Any.pack(details)).build());
    }

    public static StatusRuntimeException translate(RuntimeException error) {
        return switch (error) {
            case StatusRuntimeException grpc -> grpc;
            case InvalidValue invalid -> failure(Status.INVALID_ARGUMENT, invalid.code(), "Invalid request");
            case NotFound missing -> failure(Status.NOT_FOUND, missing.code(), "Not found");
            case AccessDenied denied -> failure(Status.PERMISSION_DENIED, denied.code(), "Employee is not allowed to do this");
            case Conflict conflict -> failure(Status.ABORTED, conflict.code(), "Changed concurrently or key reused; reload before retrying");
            case PreconditionFailed refused -> failure(Status.FAILED_PRECONDITION, refused.code(), "Precondition failed");
            case DataAccessException store -> failure(Status.UNAVAILABLE, "STORE_UNAVAILABLE", "Settings store unavailable");
            default -> {
                LOG.error("Settings operation failed: {}", error.getClass().getName());
                yield failure(Status.INTERNAL, "SETTINGS_OPERATION_FAILED", "Settings operation failed");
            }
        };
    }
}
