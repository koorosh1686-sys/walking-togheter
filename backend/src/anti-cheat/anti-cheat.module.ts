import { Module } from '@nestjs/common';
import { AntiCheatReviewController } from './anti-cheat-review.controller';
import { AntiCheatService } from './anti-cheat.service';

@Module({
  controllers: [AntiCheatReviewController],
  providers: [AntiCheatService],
  exports: [AntiCheatService],
})
export class AntiCheatModule {}
