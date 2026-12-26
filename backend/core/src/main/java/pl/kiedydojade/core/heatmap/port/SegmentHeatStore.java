package pl.kiedydojade.core.heatmap.port;

import java.util.List;
import pl.kiedydojade.domain.heatmap.HeatFilter;
import pl.kiedydojade.domain.heatmap.SegmentHeat;

/** The measured crossings of the road segments, pooled for the heatmap. */
public interface SegmentHeatStore {
    /** One row per segment crossed at least once in the filter's window (see {@link SegmentHeat}). */
    List<SegmentHeat> heat(HeatFilter filter);

    /** The same from the stored crossings as they are now, whatever the store remembers. */
    default List<SegmentHeat> fresh(HeatFilter filter) {
        return heat(filter);
    }
}
