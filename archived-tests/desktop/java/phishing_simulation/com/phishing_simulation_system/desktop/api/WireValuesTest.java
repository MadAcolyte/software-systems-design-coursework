package phishing_simulation.com.phishing_simulation_system.desktop.api;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class WireValuesTest {
    @Test void snapshotsOwnTheirCollections() {
        var ids = new ArrayList<>(List.of(1L));
        var campaign = new CampaignDto(1, "Draft", "DRAFT", 1, 1, 1,
                "2030-01-01T00:00:00Z", "2030-01-02T00:00:00Z", null, ids, null, null);
        ids.clear();
        assertEquals(List.of(1L), campaign.employeeIds());
        assertThrows(UnsupportedOperationException.class, () -> campaign.employeeIds().clear());
        assertThrows(NullPointerException.class, () -> new ExecutionDto.Participants(null, false));
        assertThrows(NullPointerException.class, () -> new HistoryDto.Messages(java.util.Arrays.asList((HistoryDto.Message)null), false));
    }
}
