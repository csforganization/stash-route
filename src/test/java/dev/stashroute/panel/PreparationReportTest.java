package dev.stashroute.panel;

import static org.junit.jupiter.api.Assertions.*;

import dev.stashroute.storage.VanillaTestBootstrap;
import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.transfer.TransferController.Reason;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PreparationReportTest {
    @BeforeAll static void setup() { VanillaTestBootstrap.initialize(); }

    @Test void confirmedBarExcludesCarriedAndSurplusAndDetailsRetainIconsAndStepEdges() {
        var target = ItemIdentity.of(new ItemStack(Items.STONE));
        var ingredient = ItemIdentity.of(new ItemStack(Items.DIAMOND));
        var fullName = "长清单 · ".repeat(50);
        var r = new PreparationResult(new ProjectionRequest(fullName, Map.of(target, 5L), false, true),
                Map.of(target, 2L), Map.of(ingredient, 4L), List.of(
                new PreparationResult.Step(ingredient, 1, 4, 0, PreparationResult.StepState.NO_RECIPE, List.of()),
                new PreparationResult.Step(target, 6, 1, 0, PreparationResult.StepState.BLOCKED_MATERIAL, List.of(0))),
                Map.of(target, 1L), Map.of(ingredient, 8L), Map.of(ingredient, 2L), Reason.INVENTORY_FULL,
                false, PreparationResult.Issue.STOCK, Reason.NO_STOCK, false);
        var model = PreparationReportModel.from(r);
        assertEquals(BigInteger.valueOf(2), model.returned());
        assertEquals(BigInteger.valueOf(5), model.requested());
        assertEquals(40, model.filledPixels(100));
        var rows = model.entries();
        assertEquals(PreparationMessages.summary(r), rows.getFirst().text());
        assertEquals(PreparationReportModel.Tone.FAILURE, rows.getFirst().tone());
        assertEquals(PreparationReportModel.Tone.ADVICE, rows.get(1).tone());
        assertTrue(rows.stream().anyMatch(row -> row.text().equals(Component.literal(fullName))));
        assertEquals(8, rows.stream().filter(row -> !row.icon().isEmpty()).count());
        for (String section : List.of("outstanding", "report_stored", "carried", "surplus_stored", "surplus_carried", "raw", "stack")) {
            assertTrue(rows.stream().anyMatch(row -> row.tone() == PreparationReportModel.Tone.SECTION
                    && row.text().equals(PreparationScreen.label(section))), section);
        }
        assertTrue(rows.stream().anyMatch(row -> PreparationScreen.label("requires", "#1").equals(row.text())));
        assertEquals(PreparationScreen.label("cache_hint"), rows.getLast().text());
    }

    @Test void recoveryAndUncertainSurplusPrecedeInventoryRowsWithoutRetryAdvice() {
        var target = ItemIdentity.of(new ItemStack(Items.STONE));
        var r = new PreparationResult(new ProjectionRequest("", Map.of(target, 1L), false, false),
                Map.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Reason.NONE,
                true, PreparationResult.Issue.RETURN_FAILED, Reason.INTERFERENCE, true);
        var model = PreparationReportModel.from(r);
        assertEquals(0, model.filledPixels(234));
        assertEquals(Component.translatable("stashroute.recovery"), model.entries().get(1).text());
        assertEquals(PreparationScreen.label("surplus_uncertain"), model.entries().get(2).text());
        assertFalse(model.entries().stream().anyMatch(row -> row.tone() == PreparationReportModel.Tone.ADVICE));
    }

    @Test void fullAndAlmostFullCountsStayDistinctAtLongLimit() {
        var max = BigInteger.valueOf(Long.MAX_VALUE);
        assertEquals(389, new PreparationReportModel(max.subtract(BigInteger.ONE), max, List.of()).filledPixels(390));
        assertEquals(390, new PreparationReportModel(max, max, List.of()).filledPixels(390));
        assertEquals(0, new PreparationReportModel(BigInteger.ZERO, BigInteger.ZERO, List.of()).filledPixels(390));
    }

    @Test void longWrappedReportsAreReachableWithoutFooterOverlapAtDifferentGuiScales() {
        for (int[] size : List.of(new int[]{120, 100}, new int[]{255, 141}, new int[]{320, 240}, new int[]{800, 450})) {
            var layout = PreparationReportLayout.at(size[0], size[1], 3);
            assertTrue(layout.left() >= 0 && layout.left() + layout.width() <= size[0]);
            assertTrue(layout.top() >= 0 && layout.bottom() <= size[1]);
            assertTrue(layout.listY() > layout.barY() + 4);
            assertTrue(layout.listY() + layout.rows() * PreparationReportLayout.ROW_HEIGHT <= layout.footerY());
            int count = 99;
            var visited = IntStream.range(0, layout.pages(count)).flatMap(page -> {
                int first = layout.firstLine(page, count);
                return IntStream.range(first, Math.min(count, first + layout.rows()));
            }).toArray();
            assertArrayEquals(IntStream.range(0, count).toArray(), visited);
            assertEquals(layout.pages(count) - 1, layout.firstLine(1000, count) / layout.rows());
            assertEquals(1, layout.pages(0));
        }
    }
}
