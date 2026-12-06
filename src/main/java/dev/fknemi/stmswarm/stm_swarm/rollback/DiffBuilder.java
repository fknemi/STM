package dev.fknemi.stmswarm.stm_swarm.rollback;

import java.util.List;

public final class DiffBuilder {

	private static final int MAX_DIFF_LINES = 1000;

	public String diff(String before, String after) {
		if (before.equals(after)) {
			return "";
		}
		List<String> left = before.lines().toList();
		List<String> right = after.lines().toList();
		if (left.size() > MAX_DIFF_LINES || right.size() > MAX_DIFF_LINES) {
			return fullReplacement(left, right);
		}
		int[][] lcs = lcsTable(left, right);
		StringBuilder out = new StringBuilder();
		int i = 0;
		int j = 0;
		while (i < left.size() && j < right.size()) {
			if (left.get(i).equals(right.get(j))) {
				out.append("  ").append(left.get(i)).append('\n');
				i++;
				j++;
			}
			else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
				out.append("- ").append(left.get(i++)).append('\n');
			}
			else {
				out.append("+ ").append(right.get(j++)).append('\n');
			}
		}
		while (i < left.size()) {
			out.append("- ").append(left.get(i++)).append('\n');
		}
		while (j < right.size()) {
			out.append("+ ").append(right.get(j++)).append('\n');
		}
		return out.toString();
	}

	private static int[][] lcsTable(List<String> left, List<String> right) {
		int[][] table = new int[left.size() + 1][right.size() + 1];
		for (int i = left.size() - 1; i >= 0; i--) {
			for (int j = right.size() - 1; j >= 0; j--) {
				table[i][j] = left.get(i).equals(right.get(j)) ? table[i + 1][j + 1] + 1
						: Math.max(table[i + 1][j], table[i][j + 1]);
			}
		}
		return table;
	}

	private static String fullReplacement(List<String> left, List<String> right) {
		StringBuilder out = new StringBuilder();
		left.forEach(line -> out.append("- ").append(line).append('\n'));
		right.forEach(line -> out.append("+ ").append(line).append('\n'));
		return out.toString();
	}

}
