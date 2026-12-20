/**
 * Leveling formula: level = floor(total_distance_km / 10) + 1
 */
export function calculateLevel(totalDistanceMeters: number): number {
  const safeKm = Math.max(0, totalDistanceMeters / 1000);
  return Math.floor(safeKm / 10) + 1;
}

export function calculateLevelProgress(totalDistanceMeters: number) {
  const safeKm = Math.max(0, totalDistanceMeters / 1000);
  const level = calculateLevel(totalDistanceMeters);
  const currentLevelStartKm = (level - 1) * 10;
  const nextLevelTargetKm = level * 10;
  const progressFraction = Math.min(1, Math.max(0, (safeKm - currentLevelStartKm) / 10));

  return {
    level,
    total_distance_km: Number(safeKm.toFixed(2)),
    current_level_start_km: currentLevelStartKm,
    next_level_target_km: nextLevelTargetKm,
    progress_percent: Math.round(progressFraction * 100),
  };
}
