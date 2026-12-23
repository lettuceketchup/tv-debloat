package io.github.lettuceketchup.tvhome;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class OrderTest {
    static void eq(List<String> got, String... want) {
        if (!got.equals(Arrays.asList(want))) throw new AssertionError(got + " != " + Arrays.asList(want));
    }

    public static void main(String[] x) {
        List<String> none = Collections.emptyList(), abc = Arrays.asList("a", "b", "c");
        eq(Order.apply(none, abc, none), "a", "b", "c");
        eq(Order.apply(Arrays.asList("c", "a"), abc, none), "c", "a", "b");      // new apps go last
        eq(Order.apply(Arrays.asList("gone", "b"), abc, none), "b", "a", "c");   // uninstalled app
        eq(Order.apply(Arrays.asList("b", "b"), abc, Arrays.asList("a")), "b", "c"); // repeat, hidden
        eq(Order.apply(Arrays.asList("a"), abc, abc));                             // hidden wins
        String at = null;
        StringBuilder seq = new StringBuilder();
        for (int i = 0; i < 4; i++) seq.append(at = Order.next(abc, at, false, null));
        if (!seq.toString().equals("abca")) throw new AssertionError(seq);
        if (!Order.next(abc, "removed", false, null).equals("a")) throw new AssertionError();
        Random r = new Random(1);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String n = Order.next(abc, at, true, r);
            if (n.equals(at)) throw new AssertionError("repeated " + n);
            seen.add(at = n);
        }
        if (seen.size() != 3) throw new AssertionError(seen);
        if (!Order.next(Arrays.asList("a"), "a", true, r).equals("a")) throw new AssertionError();
        System.out.println("OrderTest OK");
    }
}
