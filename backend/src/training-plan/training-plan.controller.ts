import { Controller, Get } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import { Public } from '../common/decorators/public.decorator';
import { TrainingPlanService } from './training-plan.service';

@ApiTags('Training Plan')
@Controller('training-plan')
export class TrainingPlanController {
  constructor(private readonly trainingPlanService: TrainingPlanService) {}

  @Public()
  @Get('beginner')
  @ApiOperation({ summary: 'Get the 7-day beginner daily walking/running plan' })
  getBeginnerPlan() {
    return {
      success: true,
      data: {
        plan_name: '7-Day Beginner Foundation',
        days: this.trainingPlanService.getBeginnerDailyPlan(),
      },
    };
  }
}
