import { preferences } from '@kit.ArkData'
import { common } from '@kit.AbilityKit'

/**
 * 全部可调参数集中在这里。数值默认照抄 HyperOS 系统睡眠省电那一套，
 * 鸿蒙上没有“杀进程”的手，所以策略改成“抢音频焦点 + 降音量”。
 */
export class Config {
  static screenOffMin: number = 30
  static stationaryMin: number = 9
  static lightLux: number = 5
  static startHour: number = 23
  static endHour: number = 7
  static muteVolume: boolean = true      // 顺带把媒体音量压到 0，亮屏后恢复
  static monitor: boolean = false

  private static store: preferences.Preferences | null = null

  static async load(ctx: common.UIAbilityContext): Promise<void> {
    try {
      Config.store = await preferences.getPreferences(ctx, 'sleep_guard')
      Config.screenOffMin = await Config.store.get('screen_off_min', 30) as number
      Config.stationaryMin = await Config.store.get('stationary_min', 9) as number
      Config.lightLux = await Config.store.get('light_lux', 5) as number
      Config.startHour = await Config.store.get('start_hour', 23) as number
      Config.endHour = await Config.store.get('end_hour', 7) as number
      Config.muteVolume = await Config.store.get('mute_volume', true) as boolean
      Config.monitor = await Config.store.get('monitor', false) as boolean
    } catch (e) {
      console.error('[SleepGuard] 读取配置失败: ' + JSON.stringify(e))
    }
  }

  static async save(): Promise<void> {
    if (Config.store === null) {
      return
    }
    try {
      await Config.store.put('screen_off_min', Config.screenOffMin)
      await Config.store.put('stationary_min', Config.stationaryMin)
      await Config.store.put('light_lux', Config.lightLux)
      await Config.store.put('start_hour', Config.startHour)
      await Config.store.put('end_hour', Config.endHour)
      await Config.store.put('mute_volume', Config.muteVolume)
      await Config.store.put('monitor', Config.monitor)
      await Config.store.flush()
    } catch (e) {
      console.error('[SleepGuard] 保存配置失败: ' + JSON.stringify(e))
    }
  }
}
