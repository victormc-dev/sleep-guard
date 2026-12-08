import { AbilityConstant, UIAbility, Want } from '@kit.AbilityKit'
import { window } from '@kit.ArkUI'
import { BusinessError } from '@kit.BasicServicesKit'
import { Config } from '../common/Config'
import { Guard } from '../common/Guard'
import { Logger } from '../common/Logger'

export default class EntryAbility extends UIAbility {
  onCreate(want: Want, launchParam: AbilityConstant.LaunchParam): void {
    Logger.add('EntryAbility.onCreate')
    Config.load(this.context).then(() => {
      if (Config.monitor) {
        Guard.get().start(this.context).catch((e: BusinessError) => {
          Logger.add('自动恢复监控失败: ' + e.message)
        })
      }
    })
  }

  onWindowStageCreate(windowStage: window.WindowStage): void {
    windowStage.loadContent('pages/Index', (err: BusinessError) => {
      if (err.code) {
        Logger.add('加载页面失败: ' + JSON.stringify(err))
        return
      }
    })
  }

  onDestroy(): void {
    Logger.add('EntryAbility.onDestroy')
  }
}
