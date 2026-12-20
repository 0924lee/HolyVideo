// 通用小视图组件。
@Component
export struct MessageArea {
  @Prop status: string = '';
  @Prop error: string = '';

  build() {
    Column({ space: 4 }) {
      if (this.status.length > 0) {
        Text(this.status)
          .fontSize(12)
          .fontColor('#6B7280')
          .width('100%')
      }
      if (this.error.length > 0) {
        Text(this.error)
          .fontSize(12)
          .fontColor('#DC2626')
          .width('100%')
      }
    }
    .width('100%')
    .alignItems(HorizontalAlign.Start)
  }
}

@Component
export struct TagChip {
  @Prop text: string = '';

  build() {
    Text(this.text)
      .fontSize(10)
      .fontColor('#2563EB')
      .backgroundColor('#DBEAFE')
      .padding({ left: 6, right: 6, top: 2, bottom: 2 })
      .borderRadius(8)
      .margin({ right: 4 })
  }
}
