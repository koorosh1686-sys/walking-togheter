import { Injectable, Logger } from '@nestjs/common';
import { Cron, CronExpression } from '@nestjs/schedule';
import { RacesService } from './races.service';

@Injectable()
export class RaceFinalizerScheduler {
  private readonly logger = new Logger(RaceFinalizerScheduler.name);

  constructor(private readonly racesService: RacesService) {}

  /**
   * Automatically finalizes expired Sprint and 24-hour Endurance races using UTC.
   */
  @Cron('*/15 * * * * *')
  async handleExpiredRaces() {
    const finalizedCount = await this.racesService.finalizeExpiredRaces();
    if (finalizedCount > 0) {
      this.logger.log(`Auto-finalized ${finalizedCount} expired race(s).`);
    }
  }

  /**
   * Daily cleanup job purging raw GPS telemetry points past their 14-day retention window.
   */
  @Cron(CronExpression.EVERY_DAY_AT_3AM)
  async handleRawTelemetryRetention() {
    const deletedCount = await this.racesService.purgeExpiredRawPoints();
    if (deletedCount > 0) {
      this.logger.log(`Purged ${deletedCount} expired raw telemetry point(s).`);
    }
  }
}
