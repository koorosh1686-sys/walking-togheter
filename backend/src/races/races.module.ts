import { Module } from '@nestjs/common';
import { AntiCheatModule } from '../anti-cheat/anti-cheat.module';
import { FriendsModule } from '../friends/friends.module';
import { UsersModule } from '../users/users.module';
import { RaceFinalizerScheduler } from './race-finalizer.scheduler';
import { RaceRoomsController } from './race-rooms.controller';
import { RaceRoomsService } from './race-rooms.service';
import { RacesController } from './races.controller';
import { RacesService } from './races.service';

@Module({
  imports: [AntiCheatModule, UsersModule, FriendsModule],
  controllers: [RacesController, RaceRoomsController],
  providers: [RacesService, RaceRoomsService, RaceFinalizerScheduler],
  exports: [RacesService, RaceRoomsService],
})
export class RacesModule {}
