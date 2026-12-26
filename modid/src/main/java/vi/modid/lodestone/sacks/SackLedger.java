package vi.modid.lodestone.sacks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import vi.modid.skyblock.Text;

/**
 * Works out what the "[Sacks]" messages really mean for a tracker. Items that turn into a higher form of themselves
 * count once, and items you sell or take out are left alone:
 * <ul>
 * <li><b>Compacted in one message</b> ("+3 Enchanted Coal", "-480 Coal"): both are passed on, which evens out. With
 * onlyNew neither is, for trackers whose totals may not have the raw items in them.</li>
 * <li><b>Compacted over two messages</b>, up to a minute apart and in either order: the higher form is not passed on, or
 * taken back if it already was. A loss only counts as compacted once as much of the higher form came in as it makes, so
 * selling a big pile does not swallow the next few finds.</li>
 * <li><b>Supercrafted</b>: the chat line comes first and says what is about to come in. Neither side is passed on.</li>
 * <li><b>From the Bazaar</b>: the chat line comes first, and the items show up in a [Sacks] message up to 30 seconds
 * later, sometimes mixed with items you found. That many are not passed on.</li>
 * <li>Any other loss was sold or taken out, and is not passed on.</li>
 * </ul>
 * Each tracker has its own ledger and gives it every other chat line ({@link #onChat}) and [Sacks] message once.
 */
public final class SackLedger {
	/** amount is negative for items that were turned into something else. */
	public record Change(String name, long amount) {
	}

	/** Something seen lately whose other half may still come. */
	private static final class Open {
		final String name;
		final long at;
		long amount;

		Open(String name, long amount, long at) {
			this.name = name;
			this.amount = amount;
			this.at = at;
		}
	}

	private static final long KEEP_MS = 60_000;

	private final boolean onlyNew;
	private final List<Open> crafted = new ArrayList<>();
	private final List<Open> bought = new ArrayList<>();
	private final List<Open> gained = new ArrayList<>(); // higher forms that nothing was seen to turn into
	private final List<Open> lost = new ArrayList<>();

	public SackLedger(boolean onlyNew) {
		this.onlyNew = onlyNew;
	}

	/** Notes chat lines about items that are about to reach the sacks without being found: supercrafts and the Bazaar. */
	public void onChat(String plain) {
		SackMessages.ifSupercraftMessage(plain, this::crafted);
		SackMessages.ifBazaarItems(plain, this::bought);
	}

	private void bought(String name, long amount) {
		long now = System.currentTimeMillis();
		forgetOld(now);
		bought.add(new Open(name, amount, now));
	}

	private void crafted(String name, long amount) {
		long now = System.currentTimeMillis();
		forgetOld(now);
		crafted.add(new Open(name, amount, now));
	}

	private void forgetOld(long now) {
		for (List<Open> list : List.of(crafted, bought, gained, lost)) {
			list.removeIf(o -> now - o.at > KEEP_MS);
		}
	}

	/** What a tracker should add (and take away) for this message's hover text, gains first. */
	public List<Change> read(String hover) {
		long now = System.currentTimeMillis();
		forgetOld(now);
		Map<String, Long> in = new LinkedHashMap<>();
		Map<String, Long> out = new LinkedHashMap<>();
		SackMessages.forEachAddedItem(Text.strip(hover), (name, amount) -> in.merge(name, amount, Long::sum));
		SackMessages.forEachRemovedItem(Text.strip(hover), (name, amount) -> out.merge(name, amount, Long::sum));

		in.replaceAll((name, amount) -> amount - take(bought, name, amount));

		// supercrafted items and what they were made of cancel out
		for (Map.Entry<String, Long> e : in.entrySet()) {
			long made = take(crafted, e.getKey(), e.getValue());
			e.setValue(e.getValue() - made);
			cover(out, ItemForm.of(e.getKey()), made, null);
		}

		Map<String, Long> result = new LinkedHashMap<>(in);
		List<String> gains = new ArrayList<>(in.keySet());
		gains.sort(Comparator.comparingLong(name -> ItemForm.of(name).units()));
		for (String name : gains) {
			ItemForm form = ItemForm.of(name);
			long unexplained = cover(out, form, in.get(name), onlyNew ? null : result) / form.units();
			if (onlyNew) {
				result.put(name, unexplained);
			}
			if (form.units() > 1 && unexplained > 0) {
				gained.add(new Open(name, unexplained, now));
			}
		}
		out.forEach((name, amount) -> {
			if (amount > 0) {
				lost.add(new Open(name, amount, now));
			}
		});
		matchEarlier(result);

		List<Change> changes = new ArrayList<>();
		result.forEach((name, amount) -> {
			if (amount != 0) {
				changes.add(new Change(name, amount));
			}
		});
		changes.sort(Comparator.comparing(c -> c.amount() < 0));
		return changes;
	}

	/**
	 * Uses the losses to explain this many of a higher form, and notes them in result. Never more than it takes to make
	 * them: the rest was sold. Returns the raw items' worth that no loss explains.
	 */
	private static long cover(Map<String, Long> losses, ItemForm made, long count, Map<String, Long> result) {
		long units = count * made.units();
		List<String> names = new ArrayList<>(losses.keySet());
		names.removeIf(name -> !made.isMadeFrom(ItemForm.of(name)));
		names.sort(Comparator.comparingLong(name -> -ItemForm.of(name).units()));
		for (String name : names) {
			long each = ItemForm.of(name).units();
			long used = Math.min(losses.get(name), units / each);
			units -= used * each;
			losses.merge(name, -used, Long::sum);
			if (result != null) {
				result.merge(name, -used, Long::sum);
			}
		}
		return units;
	}

	/** Pairs losses with higher forms from another message. */
	private void matchEarlier(Map<String, Long> result) {
		for (Iterator<Open> it = lost.iterator(); it.hasNext(); ) {
			Open loss = it.next();
			ItemForm from = ItemForm.of(loss.name);
			for (String name : gained.stream().map(o -> o.name).distinct().toList()) {
				ItemForm to = ItemForm.of(name);
				long makes = loss.amount * from.units() / to.units();
				long seen = gained.stream().filter(o -> o.name.equals(name)).mapToLong(o -> o.amount).sum();
				if (to.isMadeFrom(from) && makes > 0 && seen >= makes) {
					take(gained, name, makes);
					result.merge(name, -makes, Long::sum);
					it.remove();
					break;
				}
			}
		}
	}

	/** Takes up to max of an item off a list, oldest first. Returns how many there were. */
	private static long take(List<Open> list, String name, long max) {
		long left = max;
		for (Open o : list) {
			if (o.name.equals(name)) {
				long used = Math.min(left, o.amount);
				o.amount -= used;
				left -= used;
			}
		}
		list.removeIf(o -> o.amount <= 0);
		return max - left;
	}
}
