import { Injectable, Logger } from '@nestjs/common';
import { Cron, CronExpression } from '@nestjs/schedule';
import { RaceRoomsService } from './race-rooms.service';
import { RacesService } from './races.service';

@Injectable()
export class RaceFinalizerScheduler {
  private readonly logger = new Logger(RaceFinalizerScheduler.name);

  constructor(
    private readonly racesService: RacesService,
    private readonly raceRoomsService: RaceRoomsService,
  ) {}

  /**
   * Transitions multiplayer race room countdowns, finalizes elapsed rooms,
   * and expires stale waiting rooms and invitations.
   */
  @Cron('*/3 * * * * *')
  async handleRaceRoomLifecycle() {
    const { startedCount, finalizedCount, expiredCount } =
      await this.raceRoomsService.processLifecycleTick();
    if (startedCount > 0 || finalizedCount > 0 || expiredCount > 0) {
      this.logger.log(
        `Race room tick: started=${startedCount}, finalized=${finalizedCount}, expired=${expiredCount}`,
      );
    }
  }

  /**
   * Automatically finalizes expired legacy 1v1 Sprint and 24-hour Endurance races using UTC.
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
