package com.loggpt.embedding.adapter.out.qdrant;

import com.loggpt.embedding.domain.model.LogEvent;
import com.loggpt.embedding.domain.port.out.LogEmbeddingPort;
import com.google.common.util.concurrent.ListenableFuture;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Collections.Distance;
import io.qdrant.client.grpc.Collections.VectorParams;
import io.qdrant.client.grpc.JsonWithInt.Value;
import io.qdrant.client.grpc.Points.PointStruct;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static io.qdrant.client.PointIdFactory.id;
import static io.qdrant.client.ValueFactory.value;
import static io.qdrant.client.VectorsFactory.vectors;

@Slf4j
@Component
public class QdrantEmbeddingAdapter implements LogEmbeddingPort {

    private static final long TIMEOUT_SECONDS = 10;

    private final QdrantClient client;
    private final String collection;
    private final int vectorSize;

    public QdrantEmbeddingAdapter(
            QdrantClient client,
            @org.springframework.beans.factory.annotation.Value("${qdrant.collection}") String collection,
            @org.springframework.beans.factory.annotation.Value("${qdrant.vector-size}") int vectorSize) {
        this.client = client;
        this.collection = collection;
        this.vectorSize = vectorSize;
    }

    @PostConstruct
    void ensureCollection() {
        if (await(client.collectionExistsAsync(collection))) {
            return;
        }
        await(client.createCollectionAsync(collection, VectorParams.newBuilder()
                .setSize(vectorSize)
                .setDistance(Distance.Cosine)
                .build()));
        log.info("Created Qdrant collection '{}'", collection);
    }

    @Override
    public void store(LogEvent logEvent, float[] embedding) {
        UUID pointId = pointId(logEvent);

        if (!await(client.retrieveAsync(collection, id(pointId), false, false, null)).isEmpty()) {
            log.warn("Point {} already exists in collection '{}', overwriting (service={} traceId={})",
                    pointId, collection, logEvent.service(), logEvent.traceId());
        }

        await(client.upsertAsync(collection, List.of(PointStruct.newBuilder()
                .setId(id(pointId))
                .setVectors(vectors(embedding))
                .putAllPayload(payload(logEvent))
                .build())));
        log.debug("Stored point {} in collection '{}'", pointId, collection);
    }

    /** Name-based UUID, so the same log event always maps to the same point. */
    static UUID pointId(LogEvent event) {
        String key = String.join("|",
                String.valueOf(event.timestamp()), event.service(), event.level(),
                event.traceId(), event.spanId(), event.message());
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, Value> payload(LogEvent event) {
        Map<String, Value> payload = new HashMap<>();
        putIfPresent(payload, "timestamp", event.timestamp() == null ? null : event.timestamp().toString());
        putIfPresent(payload, "level", event.level());
        putIfPresent(payload, "service", event.service());
        putIfPresent(payload, "message", event.message());
        putIfPresent(payload, "traceId", event.traceId());
        putIfPresent(payload, "spanId", event.spanId());
        return payload;
    }

    private static void putIfPresent(Map<String, Value> payload, String key, String text) {
        if (text != null) {
            payload.put(key, value(text));
        }
    }

    // Failures propagate so the Kafka listener's error handler can retry the record
    private static <T> T await(ListenableFuture<T> future) {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling Qdrant", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Qdrant call failed", e);
        }
    }
}
