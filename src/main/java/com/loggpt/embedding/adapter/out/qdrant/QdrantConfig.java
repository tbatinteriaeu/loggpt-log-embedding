package com.loggpt.embedding.adapter.out.qdrant;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QdrantConfig {

    @Bean
    public QdrantClient qdrantClient(@Value("${qdrant.host}") String host,
                                     @Value("${qdrant.port}") int port) {
        // Plaintext gRPC: intended for a local or private-network Qdrant
        return new QdrantClient(QdrantGrpcClient.newBuilder(host, port, false).build());
    }
}
