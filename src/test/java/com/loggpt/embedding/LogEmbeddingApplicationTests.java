package com.loggpt.embedding;

import com.loggpt.embedding.domain.port.out.LogEmbeddingPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {"logs.raw"})
class LogEmbeddingApplicationTests {

    @MockitoBean
    private LogEmbeddingPort logEmbeddingPort; // no Qdrant needed here

    @Test
    void contextLoads() {
    }
}
