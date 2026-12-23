import SwiftUI

struct WelcomeView:View {
    let done:()->Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var page=0
    // Native iPad features only; Android's layer/AI handwriting workflows aren't promised here.
    let slides:[(String,String,String,Int)] = [
        ("ХОЛСТ","Места хватит для мысли","Передвигайте лист пальцами, сведите или разведите два пальца для изменения масштаба. В бесконечной тетради Folio расширяет рабочую область.",0),
        ("ПЕРО","Пишите так, как удобно вам","Нажим и наклон влияют на штрих на поддерживаемом Apple Pencil. Рисование пальцем можно включить в «Мастерской».",1),
        ("ЖЕСТЫ","Инструменты у наконечника","На поддерживаемых моделях настройте двойной тап или сжатие Pencil Pro в «Мастерской». Например, откройте круговой пенал с инструментами и цветами.",2),
        ("ИСТОРИЯ","Один шаг назад или вперёд","Коротко коснитесь экрана двумя пальцами одновременно, чтобы отменить действие. Кнопки отмены и повтора возвращают нужный шаг.",3),
        ("ЛАСТИК","Выберите способ стирания","В параметрах ластика есть «По кругу» и «Штрих целиком». При поддержке наведения можно видеть наконечник перед касанием.",5),
        ("ФАЙЛЫ","Сохраните идеи в нужном формате","Импортируйте PDF или изображение через библиотеку: PDF станет фоновыми растровыми страницами. Экспортируйте редактируемую .folioipad, PDF со всеми страницами или PNG текущей страницы.",4)]
    var body:some View {
        VStack(spacing:0) {
            HStack {
                Text("Folio").font(.title2.weight(.semibold))
                Spacer()
                Button("Пропустить",action:done).accessibilityIdentifier("skipWelcome")
            }.padding(.horizontal,24).padding(.vertical,16)
            TabView(selection:$page) {
                ForEach(slides.indices,id:\.self) { i in
                    ScrollView {
                        VStack(alignment:.leading,spacing:22) {
                            FeatureAnimation(feature:slides[i].3).frame(height:260).accessibilityHidden(true)
                            VStack(alignment:.leading,spacing:12) {
                                Text(String(format:"%02d / %02d · %@",i+1,slides.count,slides[i].0))
                                    .font(.caption.weight(.semibold)).tracking(1).foregroundStyle(Color(uiColor:FolioTheme.accent))
                                Text(slides[i].1).font(.largeTitle.weight(.semibold)).accessibilityAddTraits(.isHeader)
                                Text(slides[i].2).font(.title3).foregroundStyle(.primary).fixedSize(horizontal:false,vertical:true)
                            }.frame(maxWidth:.infinity,alignment:.leading).padding(24)
                                .background(.white,in:RoundedRectangle(cornerRadius:26))
                        }.frame(maxWidth:620).padding(.horizontal,24).padding(.vertical,16)
                            .frame(maxWidth:.infinity)
                    }.tag(i)
                }
            }.tabViewStyle(.page(indexDisplayMode:.never))
            VStack(spacing:12) {
                HStack(spacing:5) {
                    ForEach(slides.indices,id:\.self){ i in
                        Capsule().fill(i<=page ? Color(uiColor:FolioTheme.accent):Color(uiColor:.systemGray4)).frame(height:4)
                    }
                }.accessibilityHidden(true)
                HStack {
                    Button { go(page-1) } label: { Text("Назад").frame(maxWidth:.infinity,minHeight:44) }
                        .buttonStyle(.bordered).buttonBorderShape(.capsule).disabled(page==0)
                    Button { if page==slides.count-1 { done() } else { go(page+1) } } label: {
                        Text(page==slides.count-1 ? "Открыть Folio":"Продолжить").frame(maxWidth:.infinity,minHeight:44)
                    }.buttonStyle(.borderedProminent).buttonBorderShape(.capsule)
                }
            }.frame(maxWidth:620).padding(.horizontal,24).padding(.bottom,20)
        }.background(Color(uiColor:FolioTheme.paper)).tint(Color(uiColor:FolioTheme.accent))
    }
    private func go(_ index:Int){
        guard slides.indices.contains(index) else { return }
        if reduceMotion { page=index }
        else { withAnimation(.easeInOut(duration:0.22)) { page=index } }
    }
}

struct FeatureAnimation:View {
    let feature:Int
    @Environment(\.accessibilityReduceMotion) var reduceMotion
    @State private var animate=false
    var body:some View {
        ZStack {
            RoundedRectangle(cornerRadius:36).fill(.white).shadow(color:.black.opacity(0.05),radius:30,y:14)
            if feature == 0 {
                Canvas { context,size in
                    for x in stride(from:0.0,to:size.width,by:28) { for y in stride(from:0.0,to:size.height,by:28) { context.fill(Path(ellipseIn:CGRect(x:x,y:y,width:2,height:2)),with:.color(.gray.opacity(0.2))) } }
                }.clipShape(RoundedRectangle(cornerRadius:36))
                Image(systemName:"arrow.up.left.and.arrow.down.right").font(.system(size:76,weight:.ultraLight)).scaleEffect(animate ? 1.2:0.85)
            } else if feature == 1 {
                WaveShape().trim(from:0,to:animate ? 1:0.02).stroke(Color(uiColor:FolioTheme.accent),style:StrokeStyle(lineWidth:12,lineCap:.round)).padding(60)
                Image(systemName:"pencil.tip").font(.system(size:42)).rotationEffect(.degrees(animate ? 20:-20)).offset(x:animate ? 130:-130,y:20)
            } else if feature == 2 {
                ForEach(0..<6) { i in
                    let a=Double(i)*Double.pi/3
                    Image(systemName:FolioTool.allCases[i].symbol).font(.system(size:27)).frame(width:54,height:54).background(Color(uiColor:FolioTheme.paper),in:Circle())
                        .offset(x:cos(a)*(animate ? 90:0),y:sin(a)*(animate ? 90:0)).opacity(animate ? 1:0)
                }
                Image(systemName:"pencil.tip").font(.system(size:34)).rotationEffect(.degrees(-30))
            } else if feature == 3 {
                WaveShape().trim(from:0,to:animate ? 0:1).stroke(Color(uiColor:FolioTheme.accent),style:StrokeStyle(lineWidth:5,lineCap:.round)).padding(65)
                HStack(spacing:18) { Circle().frame(width:34); Circle().frame(width:34) }.foregroundStyle(Color(uiColor:FolioTheme.accent).opacity(0.18)).scaleEffect(animate ? 0.9:1.1)
            } else if feature == 5 {
                WaveShape().trim(from:0,to:1).stroke(Color(uiColor:FolioTheme.accent),style:StrokeStyle(lineWidth:9,lineCap:.round)).padding(65)
                Circle().fill(.white).overlay(Circle().stroke(Color(uiColor:FolioTheme.accent),lineWidth:1)).frame(width:52,height:52).offset(x:animate ? 76:-76,y:0)
                Image(systemName:"eraser").font(.system(size:36)).offset(x:animate ? 76:-76,y:-32)
            } else {
                Image(systemName:"checkmark.seal").font(.system(size:94,weight:.ultraLight)).scaleEffect(animate ? 1:0.7).opacity(animate ? 1:0.4)
                ForEach(0..<3) { i in Circle().stroke(Color(uiColor:FolioTheme.accent).opacity(0.1),lineWidth:1).frame(width:CGFloat(145+i*36),height:CGFloat(145+i*36)).scaleEffect(animate ? 1.1:0.9) }
            }
        }.foregroundStyle(Color(uiColor:FolioTheme.accent))
        .onAppear { if reduceMotion { animate=true } else { withAnimation(.easeInOut(duration:0.65)) { animate=true } } }
        .onDisappear { animate=false }
    }
}

struct WaveShape:Shape {
    func path(in rect:CGRect)->Path {
        var path=Path(); path.move(to:CGPoint(x:0,y:rect.midY))
        path.addCurve(to:CGPoint(x:rect.maxX,y:rect.midY),control1:CGPoint(x:rect.width*0.3,y:-rect.height*0.3),control2:CGPoint(x:rect.width*0.65,y:rect.height*1.3))
        return path
    }
}
