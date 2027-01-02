package com.loggpt.embedding.adapter.out.qdrant;

import com.loggpt.embedding.domain.model.LogEvent;
import com.loggpt.embedding.domain.port.in.ProcessLogUseCase;
import com.loggpt.embedding.domain.port.out.EmbeddingGenerationPort;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Points.RetrievedPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;

import static io.qdrant.client.PointIdFactory.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "spring.ai.openai.api-key=test-key")
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {"logs.raw"})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class QdrantEmbeddingAdapterIntegrationTest {

    @Container
    static GenericContainer<?> qdrant = new GenericContainer<>("qdrant/qdrant:v1.21.0")
            .withExposedPorts(6333, 6334)
            .waitingFor(Wait.forHttp("/readyz").forPort(6333));

    @DynamicPropertySource
    static void qdrantProperties(DynamicPropertyRegistry registry) {
        registry.add("qdrant.host", qdrant::getHost);
        registry.add("qdrant.port", () -> qdrant.getMappedPort(6334));
    }

    @MockitoBean
    private EmbeddingGenerationPort embeddingGenerationPort; // no OpenAI calls

    @Autowired
    private ProcessLogUseCase processLogUseCase;

    @Autowired
    private QdrantClient client;

    @Test
    void storesLogAndWarnsBeforeOverwriting(CapturedOutput output) throws Exception {
        float[] embedding = new float[1536];
        embedding[0] = 1f;
        when(embeddingGenerationPort.generate(anyString())).thenReturn(embedding);
        LogEvent event = new LogEvent(
                Instant.parse("2026-12-31T12:00:00Z"), "ERROR", "checkout", "Payment failed", "trace-1", null);

        processLogUseCase.process(event);
        assertThat(output).doesNotContain("already exists");

        processLogUseCase.process(event);
        assertThat(output).contains("already exists");

        List<RetrievedPoint> points = client.retrieveAsync(
                "logs", id(QdrantEmbeddingAdapter.pointId(event)), true, false, null).get();
        assertThat(points).hasSize(1);
        assertThat(points.getFirst().getPayloadMap().get("message").getStringValue()).isEqualTo("Payment failed");
        assertThat(points.getFirst().getPayloadMap()).doesNotContainKey("spanId");
        assertThat(client.countAsync("logs").get()).isEqualTo(1L);
    }
}
