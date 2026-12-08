import sensor from '@ohos.sensor'
import { audio } from '@kit.AudioKit'
import { avSession } from '@kit.AVSessionKit'
import { wantAgent } from '@kit.AbilityKit'
import { common } from '@kit.AbilityKit'
import { BusinessError } from '@kit.BasicServicesKit'
import { backgroundTaskManager } from '@kit.BackgroundTasksKit'
import { display } from '@kit.ArkUI'
import { Logger } from './Logger'
import { Config } from './Config'

/**
 * 监控主体。
 *
 * 判定：每 30 秒轮询一次，条件是「屏幕熄灭 ≥N 分钟 + 静止 ≥M 分钟 + 光照 ≤L lux + 夜间时段」。
 * 屏幕状态用 display.getDefaultDisplaySync().state 读，比订阅系统公共事件可靠（三方订阅 system
 * common event 常常被拦）。传感器用 @ohos.sensor 的 AMBIENT_LIGHT 与 ACCELEROMETER。
 *
 * 动作：鸿蒙没有“杀进程/抢音频焦点”的公开接口，所以这里只有两条尽力而为的路：
 *   1) 建一个自己的 AVSession 并激活——系统据会话优先级去打断正在播的会话，部分播放器会自行暂停；
 *   2) 把媒体音量压到 0（用已废弃但仍存在的 AudioManager.setVolume，权限可能被拒）。
 * 两条都失败就只写日志 + 更新通知文案，不做假承诺。
 */
export class Guard {
  private static inst: Guard | null = null

  private ctx: common.UIAbilityContext | null = null
  private timerId: number = -1
  private screenOffAt: number = 0
  private lastMoveAt: number = 0
  private light: number = 999
  private armed: boolean = true
  private busy: boolean = false
  private savedVolume: number = -1
  running: boolean = false
  statusText: string = '未启动'

  static get(): Guard {
    if (Guard.inst === null) {
      Guard.inst = new Guard()
    }
    return Guard.inst
  }

  async start(ctx: common.UIAbilityContext): Promise<void> {
    if (this.running) {
      return
    }
    this.ctx = ctx
    this.statusText = '启动中…'
    this.registerSensors()
    await this.startBackgroundTask(ctx)
    this.lastMoveAt = Date.now()
    this.screenOffAt = 0
    this.armed = true
    this.timerId = setInterval(() => {
      this.tick()
    }, 30000)
    this.running = true
    this.statusText = '监控中（等待入睡）'
    Logger.add('监控启动')
  }

  stop(): void {
    if (this.timerId >= 0) {
      clearInterval(this.timerId)
      this.timerId = -1
    }
    try {
      sensor.off(sensor.SensorId.AMBIENT_LIGHT)
      sensor.off(sensor.SensorId.ACCELEROMETER)
    } catch (e) {
      Logger.add('注销传感器失败: ' + JSON.stringify(e))
    }
    this.restoreVolume()
    if (this.ctx !== null) {
      backgroundTaskManager.stopBackgroundRunning(this.ctx).catch((e: BusinessError) => {
        Logger.add('停止长时任务失败: ' + e.message)
      })
    }
    this.running = false
    this.statusText = '已停止'
    Logger.add('监控停止')
  }

  private registerSensors(): void {
    try {
      sensor.on(sensor.SensorId.AMBIENT_LIGHT, (data: sensor.LightResponse) => {
        this.light = data.intensity
      })
    } catch (e) {
      Logger.add('光照传感器不可用，将不判断光照: ' + JSON.stringify(e))
      this.light = -1
    }
    try {
      sensor.on(sensor.SensorId.ACCELEROMETER, (data: sensor.AccelerometerResponse) => {
        const g = Math.sqrt(data.x * data.x + data.y * data.y + data.z * data.z)
        if (Math.abs(g - 9.8) > 0.6) {
          this.lastMoveAt = Date.now()
        }
      })
    } catch (e) {
      Logger.add('加速度传感器不可用: ' + JSON.stringify(e))
    }
  }

  private async startBackgroundTask(ctx: common.UIAbilityContext): Promise<void> {
    try {
      const info: wantAgent.WantAgentInfo = {
        wants: [
          {
            bundleName: ctx.abilityInfo.bundleName,
            abilityName: ctx.abilityInfo.name
          }
        ],
        actionType: wantAgent.OperationType.START_ABILITY,
        requestCode: 0,
        wantAgentFlags: [wantAgent.WantAgentFlags.UPDATE_PRESENT_FLAG]
      }
      const agent = await wantAgent.getWantAgent(info)
      await backgroundTaskManager.startBackgroundRunning(
        ctx, backgroundTaskManager.BackgroundMode.AUDIO_PLAYBACK, agent)
      Logger.add('长时任务已启动（audioPlayback 模式保活）')
    } catch (e) {
      const err = e as BusinessError
      Logger.add('长时任务启动失败(' + err.code + '): ' + err.message +
        '，请确认 module.json5 已声明 backgroundModes 与 KEEP_BACKGROUND_RUNNING')
    }
  }

  /** 读屏幕状态：这是三方唯一稳定拿到的“亮着还是灭了”。 */
  private isScreenOff(): boolean {
    try {
      const d = display.getDefaultDisplaySync()
      return d.state === display.DisplayState.STATE_OFF
    } catch (e) {
      return false
    }
  }

  private inWindow(hour: number): boolean {
    const sh = Config.startHour
    const eh = Config.endHour
    if (sh <= 12) {
      return hour >= sh && hour < eh
    }
    return hour >= sh || hour < eh
  }

  private tick(): void {
    if (this.busy) {
      return
    }
    const now = Date.now()
    const off = this.isScreenOff()
    if (off) {
      if (this.screenOffAt === 0) {
        this.screenOffAt = now
        this.lastMoveAt = now
        this.armed = true
        Logger.add('检测到屏幕熄灭，开始计时')
      }
    } else if (this.screenOffAt !== 0) {
      this.screenOffAt = 0
      this.armed = true
      this.restoreVolume()
      Logger.add('屏幕点亮，重置睡眠周期')
    }
    if (this.screenOffAt === 0) {
      return
    }
    const offMin = (now - this.screenOffAt) / 60000
    const stillMin = (now - this.lastMoveAt) / 60000
    const lightOk = this.light < 0 || this.light <= Config.lightLux
    if (offMin >= Config.screenOffMin && stillMin >= Config.stationaryMin &&
      lightOk && this.inWindow(new Date().getHours())) {
      this.trigger(`息屏${Math.round(offMin)}分/静止${Math.round(stillMin)}分/光照` +
        `${this.light < 0 ? '未知' : this.light.toFixed(0)}lux`)
    }
  }

  private trigger(reason: string): void {
    if (!this.armed || this.busy) {
      return
    }
    this.armed = false
    this.busy = true
    this.statusText = '已触发：' + reason
    Logger.add('判定入睡 → ' + reason)
    this.act()
  }

  /** 动作层：先会话打断，再压音量，最后只落日志。 */
  private async act(): Promise<void> {
    await this.trySessionInterrupt()
    await this.tryMuteVolume()
    this.busy = false
  }

  private async trySessionInterrupt(): Promise<void> {
    if (this.ctx === null) {
      return
    }
    try {
      const s = await avSession.createAVSession(this.ctx, 'SleepGuard', 'audio')
      const meta: avSession.AVMetadata = {
        assetId: 'sleep-guard',
        title: '睡眠守夜人',
        artist: 'SleepGuard'
      }
      await s.setAVMetadata(meta)
      await s.activate()
      Logger.add('已激活自有 AVSession，尝试让系统的其他媒体会话让出播放')
      setTimeout(() => {
        s.deactivate().then(() => {
          s.destroy()
        }).catch((e: BusinessError) => {
          Logger.add('销毁会话失败: ' + e.message)
        })
      }, 3000)
    } catch (e) {
      const err = e as BusinessError
      Logger.add('AVSession 打断失败(' + err.code + '): ' + err.message)
    }
  }

  private async tryMuteVolume(): Promise<void> {
    if (!Config.muteVolume) {
      return
    }
    try {
      const mgr = audio.getAudioManager()
      const cur = await mgr.getVolume(audio.AudioVolumeType.MEDIA)
      if (this.savedVolume < 0) {
        this.savedVolume = cur
      }
      await mgr.setVolume(audio.AudioVolumeType.MEDIA, 0)
      Logger.add('媒体音量已压到 0（原值 ' + this.savedVolume + '，亮屏后恢复）')
    } catch (e) {
      const err = e as BusinessError
      Logger.add('压低音量失败(' + err.code + '): ' + err.message +
        '，三方应用通常没有系统音量写权限，属预期内失败')
    }
  }

  private restoreVolume(): void {
    if (this.savedVolume < 0) {
      return
    }
    const v = this.savedVolume
    this.savedVolume = -1
    const mgr = audio.getAudioManager()
    mgr.setVolume(audio.AudioVolumeType.MEDIA, v).then(() => {
      Logger.add('媒体音量已恢复到 ' + v)
    }).catch((e: BusinessError) => {
      Logger.add('恢复音量失败: ' + e.message)
    })
  }

  testNow(): void {
    Logger.add('手动测试：执行一次动作层')
    this.act()
  }
}
