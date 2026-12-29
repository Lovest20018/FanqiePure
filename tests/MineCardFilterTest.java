import io.github.lovest20018.fanqiehook.hooks.MineCardFilter;
import java.util.Arrays;
import java.util.List;

public class MineCardFilterTest {
    public enum Kind {
        GoldBalance, GameCenter, MemberCenter, MyOrder, MySeriesOrder, AdOrderItem, CreationCenter,
        CommonlyUsed, Unknown, MINE_STAGGERED_FEED
    }
    public static class Response {
        public List<?> cellViewList;
        public String marker;
    }
    public static class Cell {
        public Kind myTabCellType;
        public List<?> myTabSubCell;
        public List<?> myTabSubCellData;
        public String title;
        public Cell() {}
        Cell(Kind type) { myTabCellType = type; }
    }
    public static class ReadOnly {
        public final List<?> cellViewList = List.of();
    }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        var filter = new MineCardFilter(Response.class, Cell.class, Kind.class);
        var resp = new Response();
        check(filter.filter(null) == null && filter.filter(resp) == resp);
        var order = new Cell(Kind.MyOrder);
        var creator = new Cell(Kind.CreationCenter);
        var feed = new Cell(Kind.MINE_STAGGERED_FEED);
        resp.cellViewList = List.of(order, creator, feed, new Cell(Kind.Unknown), new Cell(Kind.AdOrderItem));
        check(filter.filter(resp) == resp);
        var common = new Cell(Kind.CommonlyUsed);
        common.title = "常用";
        var types = List.of(Kind.GameCenter, Kind.MyOrder, Kind.MemberCenter, Kind.MySeriesOrder);
        var data = List.of(order, new Cell(Kind.GameCenter), creator, order);
        common.myTabSubCell = types;
        common.myTabSubCellData = data;
        resp.marker = "unchanged";
        resp.cellViewList = List.of(common);
        var edited = (Response) filter.filter(resp);
        check(edited != resp && edited.marker == resp.marker);
        var copy = (Cell) edited.cellViewList.get(0);
        check(copy != common && copy.title == common.title);
        check(copy.myTabSubCell.equals(List.of(Kind.MyOrder, Kind.MySeriesOrder)));
        check(copy.myTabSubCellData.equals(List.of(order, creator, order)));
        check(resp.cellViewList.get(0) == common && common.myTabSubCell == types && common.myTabSubCellData == data);
        check(filter.filter(edited) == edited);
        var original = Arrays.asList(null, order, new Cell(Kind.GoldBalance), "future", feed, order);
        resp.cellViewList = original;
        var result = (Response) filter.filter(resp);
        check(result.cellViewList.equals(Arrays.asList(null, order, "future", feed, order)));
        check(resp.cellViewList == original && original.size() == 6);
        try {
            new MineCardFilter(ReadOnly.class, Cell.class, Kind.class);
            throw new AssertionError("accepted final field");
        } catch (IllegalArgumentException expected) {
            System.out.println("PASS KMP immutable lists, shared objects, orders, unknowns and model drift");
        }
    }
}
