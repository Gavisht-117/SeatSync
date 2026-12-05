package com.tiet.ticketing.bootstrap;

import com.tiet.ticketing.domain.EventType;
import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataSeederTest {

    @Test
    @DisplayName("the demo line-up covers every kind of event, at very different sizes")
    void lineUpIsVaried() {
        Set<EventType> types = DataSeeder.LINEUP.stream().map(DataSeeder.Listing::type)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(EventType.class)));
        assertThat(types).containsExactlyInAnyOrder(EventType.values());

        List<Integer> sizes = DataSeeder.LINEUP.stream().map(l -> l.rows() * l.seatsPerRow()).toList();
        assertThat(sizes).contains(72, 704);   // a chef's table and a stadium
        assertThat(DataSeeder.LINEUP).allSatisfy(l -> assertThat(l.rows()).isLessThanOrEqualTo(26));
    }

    @Test
    @DisplayName("every venue is VIP at the front, then Gold, then Silver, each at its own price")
    void seatGridFollowsTheListing() {
        DataSeeder.Listing ado = DataSeeder.LINEUP.stream()
                .filter(l -> l.headliner().equals("Ado")).findFirst().orElseThrow();

        List<Seat> grid = DataSeeder.buildSeatGrid(null, ado);

        assertThat(grid).hasSize(ado.rows() * ado.seatsPerRow());
        assertThat(grid.get(0).getLabel()).isEqualTo("A1");
        assertThat(grid.get(0).getCategory()).isEqualTo(SeatCategory.VIP);
        assertThat(grid.get(0).getPrice()).isEqualByComparingTo(BigDecimal.valueOf(ado.vipPrice()));
        Seat firstGold = grid.get(ado.vipRows() * ado.seatsPerRow());
        assertThat(firstGold.getCategory()).isEqualTo(SeatCategory.GOLD);
        assertThat(firstGold.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(ado.goldPrice()));
        Seat last = grid.get(grid.size() - 1);
        assertThat(last.getCategory()).isEqualTo(SeatCategory.SILVER);
        assertThat(last.getLabel()).isEqualTo("R" + ado.seatsPerRow());
    }

    @Test
    @DisplayName("rows beyond Z are refused rather than mis-sorted")
    void rowLettersStopAtZ() {
        assertThat(DataSeeder.rowLabel(25)).isEqualTo("Z");
        assertThatThrownBy(() -> DataSeeder.rowLabel(26)).isInstanceOf(IllegalArgumentException.class);
    }
}
