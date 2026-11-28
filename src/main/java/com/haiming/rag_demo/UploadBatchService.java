package com.haiming.rag_demo;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class UploadBatchService {

    private final TaskExecutorJobOperator jobOperator;
    private final Job pdfIngestJob;
    private final JobRepository jobRepository;

    public UploadBatchService(
            @Qualifier("asyncJobOperator") TaskExecutorJobOperator jobOperator,
            @Qualifier("pdfIngestJob") Job pdfIngestJob,
            JobRepository jobRepository
    ) {
        this.jobOperator = jobOperator;
        this.pdfIngestJob = pdfIngestJob;
        this.jobRepository = jobRepository;
    }

    public long launch(Path filePath, String source, int version) throws Exception {
        JobParameters params = new JobParametersBuilder()
                .addString("filePath", filePath.toString())
                .addString("source", source)
                .addLong("version", (long) version)
                .addLong("submittedAt", System.currentTimeMillis())
                .toJobParameters();

        JobExecution execution = jobOperator.start(pdfIngestJob, params);
        return execution.getId();
    }

    public Map<String, Object> status(long executionId) {
        JobExecution execution = jobRepository.getJobExecution(executionId);
        if (execution == null) {
            throw new IllegalArgumentException("JobExecution not found: " + executionId);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("executionId", execution.getId());
        result.put("jobName", execution.getJobInstance().getJobName());
        result.put("status", execution.getStatus().name());
        result.put("exitCode", execution.getExitStatus().getExitCode());
        result.put("submittedAt", toIso(execution.getCreateTime()));
        result.put("startedAt", toIso(execution.getStartTime()));
        result.put("endedAt", toIso(execution.getEndTime()));
        if (execution.getStatus() == BatchStatus.COMPLETED) {
            result.put("ingestedChunks", execution.getExecutionContext().getInt("ingestedChunks", 0));
        }
        return result;
    }

    public Map<String, Object> progress(long executionId) {
        JobExecution execution = jobRepository.getJobExecution(executionId);
        if (execution == null) {
            throw new IllegalArgumentException("JobExecution not found: " + executionId);
        }

        int totalPages = execution.getExecutionContext().getInt("totalPages", 0);
        int processedPages = execution.getExecutionContext().getInt("processedPages", 0);
        int ingestedChunks = execution.getExecutionContext().getInt("ingestedChunks", 0);
        if (totalPages == 0 && !execution.getStepExecutions().isEmpty()) {
            var stepExecution = execution.getStepExecutions().iterator().next();
            totalPages = stepExecution.getExecutionContext().getInt("totalPages", totalPages);
            processedPages = stepExecution.getExecutionContext().getInt("processedPages", processedPages);
            ingestedChunks = stepExecution.getExecutionContext().getInt("ingestedChunks", ingestedChunks);
        }

        int progressPercent;
        if (totalPages > 0) {
            progressPercent = Math.min(100, processedPages * 100 / totalPages);
        } else if (execution.getStatus() == BatchStatus.COMPLETED) {
            progressPercent = 100;
        } else {
            progressPercent = 0;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("executionId", execution.getId());
        result.put("jobName", execution.getJobInstance().getJobName());
        result.put("status", execution.getStatus().name());
        result.put("progressPercent", progressPercent);
        result.put("processedPages", processedPages);
        result.put("totalPages", totalPages);
        result.put("ingestedChunks", ingestedChunks);
        result.put("submittedAt", toIso(execution.getCreateTime()));
        result.put("startedAt", toIso(execution.getStartTime()));
        result.put("endedAt", toIso(execution.getEndTime()));
        return result;
    }

    private static String toIso(LocalDateTime time) {
        return time == null ? null : time.toString();
    }
}
