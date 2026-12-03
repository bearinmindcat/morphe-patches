package io.github.tro123n.blitzer.bff;

import static io.grpc.MethodDescriptor.generateFullMethodName;

/**
 */
@javax.annotation.Generated(
    value = "by gRPC proto compiler (version 1.62.2)",
    comments = "Source: bff.proto")
@io.grpc.stub.annotations.GrpcGenerated
public final class BlitzerdeBffGrpc {

  private BlitzerdeBffGrpc() {}

  public static final java.lang.String SERVICE_NAME = "graphmasters.bff.blitzerde.v1.BlitzerdeBff";

  // Static method descriptors that strictly reflect the proto.
  private static volatile io.grpc.MethodDescriptor<io.github.tro123n.blitzer.bff.ConnectRequest,
      io.github.tro123n.blitzer.bff.ConnectResponse> getConnectMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Connect",
      requestType = io.github.tro123n.blitzer.bff.ConnectRequest.class,
      responseType = io.github.tro123n.blitzer.bff.ConnectResponse.class,
      methodType = io.grpc.MethodDescriptor.MethodType.UNARY)
  public static io.grpc.MethodDescriptor<io.github.tro123n.blitzer.bff.ConnectRequest,
      io.github.tro123n.blitzer.bff.ConnectResponse> getConnectMethod() {
    io.grpc.MethodDescriptor<io.github.tro123n.blitzer.bff.ConnectRequest, io.github.tro123n.blitzer.bff.ConnectResponse> getConnectMethod;
    if ((getConnectMethod = BlitzerdeBffGrpc.getConnectMethod) == null) {
      synchronized (BlitzerdeBffGrpc.class) {
        if ((getConnectMethod = BlitzerdeBffGrpc.getConnectMethod) == null) {
          BlitzerdeBffGrpc.getConnectMethod = getConnectMethod =
              io.grpc.MethodDescriptor.<io.github.tro123n.blitzer.bff.ConnectRequest, io.github.tro123n.blitzer.bff.ConnectResponse>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.UNARY)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Connect"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  io.github.tro123n.blitzer.bff.ConnectRequest.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  io.github.tro123n.blitzer.bff.ConnectResponse.getDefaultInstance()))
              .setSchemaDescriptor(new BlitzerdeBffMethodDescriptorSupplier("Connect"))
              .build();
        }
      }
    }
    return getConnectMethod;
  }

  private static volatile io.grpc.MethodDescriptor<io.github.tro123n.blitzer.bff.UpdateClientRequest,
      io.github.tro123n.blitzer.bff.ServerUpdate> getUpdateMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Update",
      requestType = io.github.tro123n.blitzer.bff.UpdateClientRequest.class,
      responseType = io.github.tro123n.blitzer.bff.ServerUpdate.class,
      methodType = io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
  public static io.grpc.MethodDescriptor<io.github.tro123n.blitzer.bff.UpdateClientRequest,
      io.github.tro123n.blitzer.bff.ServerUpdate> getUpdateMethod() {
    io.grpc.MethodDescriptor<io.github.tro123n.blitzer.bff.UpdateClientRequest, io.github.tro123n.blitzer.bff.ServerUpdate> getUpdateMethod;
    if ((getUpdateMethod = BlitzerdeBffGrpc.getUpdateMethod) == null) {
      synchronized (BlitzerdeBffGrpc.class) {
        if ((getUpdateMethod = BlitzerdeBffGrpc.getUpdateMethod) == null) {
          BlitzerdeBffGrpc.getUpdateMethod = getUpdateMethod =
              io.grpc.MethodDescriptor.<io.github.tro123n.blitzer.bff.UpdateClientRequest, io.github.tro123n.blitzer.bff.ServerUpdate>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Update"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  io.github.tro123n.blitzer.bff.UpdateClientRequest.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  io.github.tro123n.blitzer.bff.ServerUpdate.getDefaultInstance()))
              .setSchemaDescriptor(new BlitzerdeBffMethodDescriptorSupplier("Update"))
              .build();
        }
      }
    }
    return getUpdateMethod;
  }

  /**
   * Creates a new async stub that supports all call types for the service
   */
  public static BlitzerdeBffStub newStub(io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<BlitzerdeBffStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<BlitzerdeBffStub>() {
        @java.lang.Override
        public BlitzerdeBffStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new BlitzerdeBffStub(channel, callOptions);
        }
      };
    return BlitzerdeBffStub.newStub(factory, channel);
  }

  /**
   * Creates a new blocking-style stub that supports unary and streaming output calls on the service
   */
  public static BlitzerdeBffBlockingStub newBlockingStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<BlitzerdeBffBlockingStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<BlitzerdeBffBlockingStub>() {
        @java.lang.Override
        public BlitzerdeBffBlockingStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new BlitzerdeBffBlockingStub(channel, callOptions);
        }
      };
    return BlitzerdeBffBlockingStub.newStub(factory, channel);
  }

  /**
   * Creates a new ListenableFuture-style stub that supports unary calls on the service
   */
  public static BlitzerdeBffFutureStub newFutureStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<BlitzerdeBffFutureStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<BlitzerdeBffFutureStub>() {
        @java.lang.Override
        public BlitzerdeBffFutureStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new BlitzerdeBffFutureStub(channel, callOptions);
        }
      };
    return BlitzerdeBffFutureStub.newStub(factory, channel);
  }

  /**
   */
  public interface AsyncService {

    /**
     */
    default void connect(io.github.tro123n.blitzer.bff.ConnectRequest request,
        io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.ConnectResponse> responseObserver) {
      io.grpc.stub.ServerCalls.asyncUnimplementedUnaryCall(getConnectMethod(), responseObserver);
    }

    /**
     */
    default io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.UpdateClientRequest> update(
        io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.ServerUpdate> responseObserver) {
      return io.grpc.stub.ServerCalls.asyncUnimplementedStreamingCall(getUpdateMethod(), responseObserver);
    }
  }

  /**
   * Base class for the server implementation of the service BlitzerdeBff.
   */
  public static abstract class BlitzerdeBffImplBase
      implements io.grpc.BindableService, AsyncService {

    @java.lang.Override public final io.grpc.ServerServiceDefinition bindService() {
      return BlitzerdeBffGrpc.bindService(this);
    }
  }

  /**
   * A stub to allow clients to do asynchronous rpc calls to service BlitzerdeBff.
   */
  public static final class BlitzerdeBffStub
      extends io.grpc.stub.AbstractAsyncStub<BlitzerdeBffStub> {
    private BlitzerdeBffStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected BlitzerdeBffStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new BlitzerdeBffStub(channel, callOptions);
    }

    /**
     */
    public void connect(io.github.tro123n.blitzer.bff.ConnectRequest request,
        io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.ConnectResponse> responseObserver) {
      io.grpc.stub.ClientCalls.asyncUnaryCall(
          getChannel().newCall(getConnectMethod(), getCallOptions()), request, responseObserver);
    }

    /**
     */
    public io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.UpdateClientRequest> update(
        io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.ServerUpdate> responseObserver) {
      return io.grpc.stub.ClientCalls.asyncBidiStreamingCall(
          getChannel().newCall(getUpdateMethod(), getCallOptions()), responseObserver);
    }
  }

  /**
   * A stub to allow clients to do synchronous rpc calls to service BlitzerdeBff.
   */
  public static final class BlitzerdeBffBlockingStub
      extends io.grpc.stub.AbstractBlockingStub<BlitzerdeBffBlockingStub> {
    private BlitzerdeBffBlockingStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected BlitzerdeBffBlockingStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new BlitzerdeBffBlockingStub(channel, callOptions);
    }

    /**
     */
    public io.github.tro123n.blitzer.bff.ConnectResponse connect(io.github.tro123n.blitzer.bff.ConnectRequest request) {
      return io.grpc.stub.ClientCalls.blockingUnaryCall(
          getChannel(), getConnectMethod(), getCallOptions(), request);
    }
  }

  /**
   * A stub to allow clients to do ListenableFuture-style rpc calls to service BlitzerdeBff.
   */
  public static final class BlitzerdeBffFutureStub
      extends io.grpc.stub.AbstractFutureStub<BlitzerdeBffFutureStub> {
    private BlitzerdeBffFutureStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected BlitzerdeBffFutureStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new BlitzerdeBffFutureStub(channel, callOptions);
    }

    /**
     */
    public com.google.common.util.concurrent.ListenableFuture<io.github.tro123n.blitzer.bff.ConnectResponse> connect(
        io.github.tro123n.blitzer.bff.ConnectRequest request) {
      return io.grpc.stub.ClientCalls.futureUnaryCall(
          getChannel().newCall(getConnectMethod(), getCallOptions()), request);
    }
  }

  private static final int METHODID_CONNECT = 0;
  private static final int METHODID_UPDATE = 1;

  private static final class MethodHandlers<Req, Resp> implements
      io.grpc.stub.ServerCalls.UnaryMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.ServerStreamingMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.ClientStreamingMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.BidiStreamingMethod<Req, Resp> {
    private final AsyncService serviceImpl;
    private final int methodId;

    MethodHandlers(AsyncService serviceImpl, int methodId) {
      this.serviceImpl = serviceImpl;
      this.methodId = methodId;
    }

    @java.lang.Override
    @java.lang.SuppressWarnings("unchecked")
    public void invoke(Req request, io.grpc.stub.StreamObserver<Resp> responseObserver) {
      switch (methodId) {
        case METHODID_CONNECT:
          serviceImpl.connect((io.github.tro123n.blitzer.bff.ConnectRequest) request,
              (io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.ConnectResponse>) responseObserver);
          break;
        default:
          throw new AssertionError();
      }
    }

    @java.lang.Override
    @java.lang.SuppressWarnings("unchecked")
    public io.grpc.stub.StreamObserver<Req> invoke(
        io.grpc.stub.StreamObserver<Resp> responseObserver) {
      switch (methodId) {
        case METHODID_UPDATE:
          return (io.grpc.stub.StreamObserver<Req>) serviceImpl.update(
              (io.grpc.stub.StreamObserver<io.github.tro123n.blitzer.bff.ServerUpdate>) responseObserver);
        default:
          throw new AssertionError();
      }
    }
  }

  public static final io.grpc.ServerServiceDefinition bindService(AsyncService service) {
    return io.grpc.ServerServiceDefinition.builder(getServiceDescriptor())
        .addMethod(
          getConnectMethod(),
          io.grpc.stub.ServerCalls.asyncUnaryCall(
            new MethodHandlers<
              io.github.tro123n.blitzer.bff.ConnectRequest,
              io.github.tro123n.blitzer.bff.ConnectResponse>(
                service, METHODID_CONNECT)))
        .addMethod(
          getUpdateMethod(),
          io.grpc.stub.ServerCalls.asyncBidiStreamingCall(
            new MethodHandlers<
              io.github.tro123n.blitzer.bff.UpdateClientRequest,
              io.github.tro123n.blitzer.bff.ServerUpdate>(
                service, METHODID_UPDATE)))
        .build();
  }

  private static abstract class BlitzerdeBffBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoFileDescriptorSupplier, io.grpc.protobuf.ProtoServiceDescriptorSupplier {
    BlitzerdeBffBaseDescriptorSupplier() {}

    @java.lang.Override
    public com.google.protobuf.Descriptors.FileDescriptor getFileDescriptor() {
      return io.github.tro123n.blitzer.bff.Bff.getDescriptor();
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.ServiceDescriptor getServiceDescriptor() {
      return getFileDescriptor().findServiceByName("BlitzerdeBff");
    }
  }

  private static final class BlitzerdeBffFileDescriptorSupplier
      extends BlitzerdeBffBaseDescriptorSupplier {
    BlitzerdeBffFileDescriptorSupplier() {}
  }

  private static final class BlitzerdeBffMethodDescriptorSupplier
      extends BlitzerdeBffBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoMethodDescriptorSupplier {
    private final java.lang.String methodName;

    BlitzerdeBffMethodDescriptorSupplier(java.lang.String methodName) {
      this.methodName = methodName;
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.MethodDescriptor getMethodDescriptor() {
      return getServiceDescriptor().findMethodByName(methodName);
    }
  }

  private static volatile io.grpc.ServiceDescriptor serviceDescriptor;

  public static io.grpc.ServiceDescriptor getServiceDescriptor() {
    io.grpc.ServiceDescriptor result = serviceDescriptor;
    if (result == null) {
      synchronized (BlitzerdeBffGrpc.class) {
        result = serviceDescriptor;
        if (result == null) {
          serviceDescriptor = result = io.grpc.ServiceDescriptor.newBuilder(SERVICE_NAME)
              .setSchemaDescriptor(new BlitzerdeBffFileDescriptorSupplier())
              .addMethod(getConnectMethod())
              .addMethod(getUpdateMethod())
              .build();
        }
      }
    }
    return result;
  }
}
