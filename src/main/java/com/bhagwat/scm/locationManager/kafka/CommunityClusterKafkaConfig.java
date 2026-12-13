package com.bhagwat.scm.locationManager.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import java.util.Map;

/**
 * How locationManager listens. Values are read as plain text and parsed by the consumers, whatever deserializer a shared config sets for other services.
 * A record is acknowledged only after it was applied. A failure that is the service's own trouble (the database is down) is retried with a growing wait, without limit, so no
 * event is skipped; an event that can never be applied (not JSON, no customer id) goes at once to {@code <topic>.location-manager.DLT} so it does not block the ones behind it.
 */
@Configuration
@EnableKafka
public class CommunityClusterKafkaConfig {
    /** communityManager owns this topic; it is declared here too (creating what exists changes nothing) so this service can start before it. */
    @Bean
    NewTopic communityMembershipChangedTopic(@Value("${location.kafka.topic.partitions:3}") int partitions, @Value("${location.kafka.topic.replicas:1}") int replicas) {
        return TopicBuilder.name("community.membership.changed").partitions(partitions).replicas((short) replicas).build();
    }

    @Bean
    ConsumerFactory<String, String> locationConsumerFactory(@Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrap,
                                                            @Value("${location.kafka.group-id:location-manager}") String groupId) {
        return new DefaultKafkaConsumerFactory<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.METADATA_MAX_AGE_CONFIG, 30_000,   // a topic that did not exist at start is found within 30 s
                ConsumerConfig.GROUP_ID_CONFIG, groupId,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
    }

    @Bean
    KafkaTemplate<String, String> locationDeadLetterTemplate(@Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrap) {
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all")));
    }

    @Bean
    DefaultErrorHandler locationErrorHandler(KafkaTemplate<String, String> locationDeadLetterTemplate) {
        DeadLetterPublishingRecoverer toDlt = new DeadLetterPublishingRecoverer(locationDeadLetterTemplate,
                (record, e) -> new TopicPartition(record.topic() + ".location-manager.DLT", -1));
        ExponentialBackOff wait = new ExponentialBackOff(1_000L, 2.0);
        wait.setMaxInterval(30_000L);   // no maxElapsedTime: keep trying until the cause is gone
        DefaultErrorHandler handler = new DefaultErrorHandler(toDlt, wait);
        handler.addNotRetryableExceptions(IllegalArgumentException.class, JsonProcessingException.class);
        return handler;
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(ConsumerFactory<String, String> locationConsumerFactory, DefaultErrorHandler locationErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, String> f = new ConcurrentKafkaListenerContainerFactory<>();
        f.setConsumerFactory(locationConsumerFactory);
        f.setCommonErrorHandler(locationErrorHandler);
        f.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        return f;
    }
}
