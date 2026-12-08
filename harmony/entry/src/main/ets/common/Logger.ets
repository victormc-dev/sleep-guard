export class Logger {
  private static lines: string[] = []

  private static pad(n: number): string {
    return n < 10 ? '0' + n : '' + n
  }

  static add(msg: string): void {
    const d = new Date()
    const s = `${this.pad(d.getMonth() + 1)}-${this.pad(d.getDate())} ` +
      `${this.pad(d.getHours())}:${this.pad(d.getMinutes())}:${this.pad(d.getSeconds())}  ${msg}`
    Logger.lines.push(s)
    if (Logger.lines.length > 200) {
      Logger.lines.shift()
    }
    console.info('[SleepGuard] ' + msg)
  }

  static dump(): string {
    return Logger.lines.join('\n')
  }

  /** 页面只显示最后 30 行，避免越长越卡 */
  static tail(count: number): string {
    const start = Logger.lines.length > count ? Logger.lines.length - count : 0
    let out = ''
    for (let i = start; i < Logger.lines.length; i++) {
      out += Logger.lines[i] + '\n'
    }
    return out
  }
}
