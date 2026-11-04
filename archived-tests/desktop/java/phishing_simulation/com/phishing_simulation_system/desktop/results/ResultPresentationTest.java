package phishing_simulation.com.phishing_simulation_system.desktop.results;

import java.util.List;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.HistoryDto.*;
import static org.junit.jupiter.api.Assertions.*;

class ResultPresentationTest {
    @Test void outcomesTechnicalCountsAndEmptyHistory() {
        for (String outcome:List.of("FAILED","SUCCESSFUL_DETECTION","NO_RESPONSE","UNDETERMINED"))
            assertFalse(ResultPresentation.outcome(new Participant(1,2,3,"COMPLETED",outcome,null,null)).isBlank());
        assertTrue(ResultPresentation.outcome(new Participant(1,2,3,"CANCELLED","UNDETERMINED",null,null)).contains("Cancelled"));
        String summary=ResultPresentation.summary(new Summary(5,3,1,1,1,1,1,1,1,1));
        assertTrue(summary.contains("Failed: 1 | Successful detection: 1 | No response: 1"));
        assertTrue(summary.contains("overlap"));
        assertTrue(ResultPresentation.timeline(new Messages(List.of(),false),new Events(List.of(),false)).contains("No persisted"));
    }
    @Test void timestampSequenceOrderPreservesRejectedContentAndLateReasons() {
        String at="2026-10-22T07:00:00Z", html="<script>alert('x')</script>";
        String result=ResultPresentation.timeline(new Messages(List.of(new Message("m","CANDIDATE","AI_ATTEMPT",html,"REJECTED","GEMINI",null,at,null,2,null)),true),
                new Events(List.of(new Event(3,at,"REPORT","IGNORED","LATE_ACTION"),new Event(1,at,"CLICK","APPLIED","FIRST_VALID_ACTION")),false));
        assertTrue(result.indexOf("FIRST_VALID_ACTION")<result.indexOf(html));
        assertTrue(result.indexOf(html)<result.indexOf("LATE_ACTION"));
        assertTrue(result.contains("10:00:00 +03:00"));
        assertTrue(result.contains("incomplete"));
        assertTrue(result.contains("Sent: -"));
        assertFalse(ResultPresentation.retryable(new Work("w","DELIVERY","UNCERTAIN",1,null,new Retry(true,"bad fixture"),null,0,null)));
    }
}
