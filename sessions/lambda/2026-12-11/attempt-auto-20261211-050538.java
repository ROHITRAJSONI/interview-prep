// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Deadline-aware ordered batch processor for a stream-triggered Lambda
 * (Kinesis / DynamoDB Streams with ReportBatchItemFailures).
 * Stops before the Lambda timeout and on first failure, reporting that record's
 * sequence number so the shard resumes from there (ordering preserved).
 */
public class Solution {

    record StreamRecord(String sequenceNumber, String payload) {}

    interface RecordHandler { void handle(StreamRecord r) throws Exception; }

    record Result(List<String> batchItemFailures, int processed) {}

    static Result process(List<StreamRecord> batch, RecordHandler handler,
                          LongSupplier remainingMillis, long safetyMarginMillis) {
        List<String> failures = new ArrayList<>();
        int processed = 0;
        for (int i = 0; i < batch.size(); i++) {
            StreamRecord r = batch.get(i);
            if (remainingMillis.getAsLong() <= safetyMarginMillis) {
                failures.add(r.sequenceNumber()); // out of time: retry from here
                break;
            }
            try {
                handler.handle(r);
                processed++;
            } catch (Exception e) {
                failures.add(r.sequenceNumber()); // first failure; retry from here
                break;
            }
        }
        return new Result(failures, processed);
    }

    public static void main(String[] args) {
        List<StreamRecord> batch = List.of(
                new StreamRecord("1", "ok"), new StreamRecord("2", "ok"),
                new StreamRecord("3", "bad"), new StreamRecord("4", "ok"));
        RecordHandler h = r -> { if (r.payload().equals("bad")) throw new IllegalStateException("boom"); };

        Result a = process(batch, h, () -> 10_000, 500);
        System.out.println(a);   // failures=[3], processed=2

        long[] clock = {3000, 400};
        int[] idx = {0};
        Result b = process(batch.subList(0, 2), r -> {}, () -> clock[idx[0]++], 500);
        System.out.println(b);   // failures=[2], processed=1

        Result c = process(batch.subList(0, 2), r -> {}, () -> 10_000, 500);
        System.out.println(c);   // failures=[], processed=2
    }
}
