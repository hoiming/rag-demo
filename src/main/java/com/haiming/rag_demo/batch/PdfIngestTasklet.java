package com.haiming.rag_demo.batch;

import com.haiming.rag_demo.service.PDFIngestService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
@StepScope
public class PdfIngestTasklet implements Tasklet {

    private static final int VECTOR_WRITE_BATCH_SIZE = 128;
    private static final int PAGE_CONTEXT_OVERLAP = 220;

    private final VectorStore vectorStore;
    private final PDFIngestService pdfIngestService;
    private final JobRepository jobRepository;
    private final String filePath;
    private final String source;
    private final long version;

    public PdfIngestTasklet(
            VectorStore vectorStore,
            PDFIngestService pdfIngestService,
            JobRepository jobRepository,
            @Value("#{jobParameters['filePath']}") String filePath,
            @Value("#{jobParameters['source']}") String source,
            @Value("#{jobParameters['version']}") Long version
    ) {
        this.vectorStore = vectorStore;
        this.pdfIngestService = pdfIngestService;
        this.jobRepository = jobRepository;
        this.filePath = filePath;
        this.source = source;
        this.version = version == null ? 1 : version;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        Path path = Path.of(filePath);
        List<Document> buffer = new ArrayList<>(VECTOR_WRITE_BATCH_SIZE);
        int ingestedChunks = 0;
        StepExecution stepExecution = chunkContext.getStepContext().getStepExecution();
        JobExecution jobExecution = stepExecution.getJobExecution();
        ExecutionContext stepContext = stepExecution.getExecutionContext();
        ExecutionContext jobContext = jobExecution.getExecutionContext();

        try (PDDocument pdf = Loader.loadPDF(path.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            int totalPages = pdf.getNumberOfPages();
            stepContext.putInt("totalPages", totalPages);
            stepContext.putInt("processedPages", 0);
            stepContext.putInt("ingestedChunks", 0);
            jobContext.putInt("totalPages", totalPages);
            jobContext.putInt("processedPages", 0);
            jobContext.putInt("ingestedChunks", 0);
            jobRepository.updateExecutionContext(stepExecution);
            jobRepository.updateExecutionContext(jobExecution);
            String carryOver = "";
            for (int page = 1; page <= totalPages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(pdf);
                String mergedPageText = carryOver.isEmpty() ? pageText : carryOver + "\n" + pageText;
                List<Document> chunks = pdfIngestService.splitIntoChunks(mergedPageText, source, (int) version);
                for (Document chunk : chunks) {
                    buffer.add(chunk);
                    if (buffer.size() >= VECTOR_WRITE_BATCH_SIZE) {
                        vectorStore.add(List.copyOf(buffer));
                        ingestedChunks += buffer.size();
                        buffer.clear();
                    }
                    int observedChunks = ingestedChunks + buffer.size();
                    stepContext.putInt("processedPages", page);
                    stepContext.putInt("ingestedChunks", observedChunks);
                    jobContext.putInt("processedPages", page);
                    jobContext.putInt("ingestedChunks", observedChunks);
                    jobRepository.updateExecutionContext(stepExecution);
                    jobRepository.updateExecutionContext(jobExecution);
                }
                carryOver = tail(mergedPageText, PAGE_CONTEXT_OVERLAP);
            }

            if (!buffer.isEmpty()) {
                vectorStore.add(List.copyOf(buffer));
                ingestedChunks += buffer.size();
                buffer.clear();
            }

            stepContext.putInt("ingestedChunks", ingestedChunks);
            jobContext.putInt("ingestedChunks", ingestedChunks);
            jobRepository.updateExecutionContext(stepExecution);
            jobRepository.updateExecutionContext(jobExecution);

            return RepeatStatus.FINISHED;
        }
    }

    private String tail(String text, int maxLength) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(text.length() - maxLength);
    }
}
