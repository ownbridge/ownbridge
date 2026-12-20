package app.ownbridge;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class TabOrderTest {
    private static final List<String> LEFT = Arrays.asList("PLUM", "ROSE", "LUNA", "MUSIC");

    @Test
    public void nothingSavedKeepsTheUsualOrder() {
        assertEquals(LEFT, TabOrder.apply(LEFT, ""));
    }

    @Test
    public void aSavedOrderIsFollowed() {
        assertEquals(Arrays.asList("LUNA", "PLUM", "MUSIC", "ROSE"),
                TabOrder.apply(LEFT, "LUNA,PLUM,MUSIC,ROSE"));
    }

    @Test
    public void aTabMissingFromTheSavedOrderGoesAtTheEnd() {
        assertEquals(Arrays.asList("ROSE", "PLUM", "LUNA", "MUSIC"),
                TabOrder.apply(LEFT, "ROSE,PLUM"));
    }

    @Test
    public void aSavedNameNobodyWantsAnyMoreAndRepeatsAreLeftOut() {
        assertEquals(Arrays.asList("ROSE", "PLUM", "LUNA", "MUSIC"),
                TabOrder.apply(LEFT, "ROSE,GONE,ROSE,PLUM"));
    }

    @Test
    public void theOrderSurvivesSavingAndReading() {
        List<String> order = Arrays.asList("MUSIC", "LUNA", "ROSE", "PLUM");
        assertEquals(order, TabOrder.apply(LEFT, TabOrder.format(order)));
    }
}
