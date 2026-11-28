package com.haiming.rag_demo.config;

import com.haiming.rag_demo.batch.PdfIngestTasklet;
import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.JobRegistry;
import org.springframework.batch.core.configuration.support.MapJobRegistry;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableBatchProcessing
public class BatchConfig {

    @Bean
    public JobRegistry jobRegistry() {
        return new MapJobRegistry();
    }

    @Bean
    public Step pdfIngestStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            PdfIngestTasklet pdfIngestTasklet
    ) {
        return new StepBuilder("pdfIngestStep", jobRepository)
                .tasklet(pdfIngestTasklet, transactionManager)
                .build();
    }

    @Bean
    public Job pdfIngestJob(JobRepository jobRepository, Step pdfIngestStep) {
        return new JobBuilder("pdfIngestJob", jobRepository)
                .start(pdfIngestStep)
                .build();
    }

    @Bean
    public TaskExecutorJobOperator asyncJobOperator(JobRepository jobRepository, JobRegistry jobRegistry) throws Exception {
        TaskExecutorJobOperator operator = new TaskExecutorJobOperator();
        operator.setJobRepository(jobRepository);
        operator.setJobRegistry(jobRegistry);
        operator.setTaskExecutor(new SimpleAsyncTaskExecutor("pdf-ingest-"));
        operator.afterPropertiesSet();
        return operator;
    }
}
