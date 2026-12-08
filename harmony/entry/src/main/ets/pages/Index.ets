import { common } from '@kit.AbilityKit'
import { Config } from '../common/Config'
import { Guard } from '../common/Guard'
import { Logger } from '../common/Logger'

@Entry
@Component
struct Index {
  @State status: string = '未启动'
  @State logText: string = ''
  @State screenOffMin: string = '30'
  @State stationaryMin: string = '9'
  @State lightLux: string = '5'
  @State startHour: string = '23'
  @State endHour: string = '7'
  @State muteVolume: boolean = true
  private ticker: number = -1

  aboutToAppear(): void {
    this.syncFromConfig()
    this.ticker = setInterval(() => {
      this.status = Guard.get().statusText
      this.logText = Logger.tail(30)
    }, 1000)
  }

  aboutToDisappear(): void {
    if (this.ticker >= 0) {
      clearInterval(this.ticker)
      this.ticker = -1
    }
  }

  private syncFromConfig(): void {
    this.screenOffMin = String(Config.screenOffMin)
    this.stationaryMin = String(Config.stationaryMin)
    this.lightLux = String(Config.lightLux)
    this.startHour = String(Config.startHour)
    this.endHour = String(Config.endHour)
    this.muteVolume = Config.muteVolume
  }

  private applyNumbers(): void {
    const a = parseInt(this.screenOffMin)
    const b = parseInt(this.stationaryMin)
    const c = parseInt(this.lightLux)
    const d = parseInt(this.startHour)
    const e = parseInt(this.endHour)
    if (!isNaN(a)) Config.screenOffMin = a
    if (!isNaN(b)) Config.stationaryMin = b
    if (!isNaN(c)) Config.lightLux = c
    if (!isNaN(d)) Config.startHour = d
    if (!isNaN(e)) Config.endHour = e
    Config.save()
    Logger.add(`参数更新：息屏${Config.screenOffMin}分/静止${Config.stationaryMin}分/光照${Config.lightLux}lux/${Config.startHour}-${Config.endHour}点`)
  }

  private toggleMonitor(): void {
    const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext
    if (Guard.get().running) {
      Guard.get().stop()
      Config.monitor = false
      Config.save()
    } else {
      Guard.get().start(ctx).then(() => {
        Config.monitor = true
        Config.save()
      }).catch((err: Object) => {
        Logger.add('启动失败: ' + JSON.stringify(err))
      })
    }
  }

  @Builder
  numRow(label: string, value: string, onChange: (v: string) => void) {
    Row() {
      Text(label).fontSize(13).width(96)
      TextInput({ text: value, placeholder: '' })
        .type(InputType.Number)
        .layoutWeight(1)
        .onChange(onChange)
    }
    .width('100%')
    .padding({ top: 4, bottom: 4 })
  }

  build() {
    Scroll() {
      Column({ space: 8 }) {
        Text('睡眠守夜人 · 鸿蒙版').fontSize(22).fontWeight(700).width('100%')
        Text('检测到入睡后抢占音频焦点，让喜马拉雅（及正在播放的应用）自行暂停；可选把媒体音量压到 0。' +
          '鸿蒙沙箱不允许第三方结束别的应用进程，所以这里有且只有这一种“关”的方式。')
          .fontSize(13)
          .fontColor('#666666')
          .width('100%')

        Text('状态：' + this.status).fontSize(13).width('100%').margin({ top: 8 })

        Button(Guard.get().running ? '停止监控' : '启动监控')
          .width('100%')
          .onClick(() => this.toggleMonitor())

        Button('立即抢一次音频焦点（测试）')
          .width('100%')
          .onClick(() => {
            Guard.get().testNow()
            this.status = Guard.get().statusText
          })

        Text('判定条件').fontSize(15).fontWeight(500).width('100%').margin({ top: 12 })
        this.numRow('息屏满（分钟）', this.screenOffMin, (v: string) => { this.screenOffMin = v })
        this.numRow('静止满（分钟）', this.stationaryMin, (v: string) => { this.stationaryMin = v })
        this.numRow('光照≤（lux）', this.lightLux, (v: string) => { this.lightLux = v })
        this.numRow('开始时段（时）', this.startHour, (v: string) => { this.startHour = v })
        this.numRow('结束时段（时）', this.endHour, (v: string) => { this.endHour = v })

        Row() {
          Text('顺带静音（媒体音量→0，亮屏恢复）').fontSize(13).layoutWeight(1)
          Toggle({ type: ToggleType.Switch, isOn: this.muteVolume })
            .onChange((on: boolean) => {
              this.muteVolume = on
              Config.muteVolume = on
              Config.save()
            })
        }
        .width('100%')

        Button('保存参数')
          .width('100%')
          .margin({ top: 6 })
          .onClick(() => this.applyNumbers())

        Text('日志').fontSize(15).fontWeight(500).width('100%').margin({ top: 12 })
        Text(this.logText.length > 0 ? this.logText : '（暂无日志）')
          .fontSize(11)
          .fontFamily('monospace')
          .width('100%')
          .padding(8)
          .backgroundColor('#F4F4F4')
          .borderRadius(6)
      }
      .padding(16)
      .width('100%')
    }
    .width('100%')
    .height('100%')
  }
}
