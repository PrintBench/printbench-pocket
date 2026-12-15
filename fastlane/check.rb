# Run with bundle exec ruby fastlane/check.rb. Only temporary copies are edited.
require "tmpdir"
require_relative "versions"
require_relative "screens"

def expect_failure(message)
  yield
  raise "Expected failure"
rescue RuntimeError => error
  raise unless error.message.include?(message)
end

Dir.mktmpdir do |root|
  %w[ios/PrintBench\ Pocket.xcodeproj/project.pbxproj android/app/build.gradle.kts].each do |path|
    FileUtils.mkdir_p(File.dirname("#{root}/#{path}"))
    FileUtils.cp(File.join(__dir__, "..", path), "#{root}/#{path}")
  end
  Dir.mkdir("#{root}/fastlane")
  Dir.chdir("#{root}/fastlane") do
    ios = "../ios/PrintBench Pocket.xcodeproj/project.pbxproj"
    android = "../android/app/build.gradle.kts"
    ios_build = File.read(ios)[/CURRENT_PROJECT_VERSION = (\d+)/, 1].to_i
    code = File.read(android)[/versionCode = (\d+)/, 1].to_i
    expect_failure("numeric") { Versions.prepare(:android, "1.2") }
    Versions.prepare(:ios, "2.3")
    Versions.prepare(:android, "2.3.4")
    raise unless File.read(ios).scan("MARKETING_VERSION = 2.3;").size == 4
    raise unless File.read(ios).scan("CURRENT_PROJECT_VERSION = #{ios_build + 1};").size == 4
    raise unless File.read(android).include?('versionName = "2.3.4"')
    raise unless File.read(android).include?("versionCode = #{code + 1}\n")
    File.write(ios, File.read(ios).sub("MARKETING_VERSION = 2.3;", "MARKETING_VERSION = 2.4;"))
    expect_failure("inconsistent") { Versions.prepare(:ios, "3.0") }

    options = { target: "ios" }
    FileUtils.mkdir_p("output/ios")
    image = ChunkyPNG::Image.new(2, 3)
    Screens::NAMES.each { |name| image.save("output/ios/#{name}.png") }
    expect_failure("Missing screenshot") { Screens.compare(options) }
    Screens.record(options)
    Screens.compare(options)
    # A fresh CI runner has no ignored local baselines.
    FileUtils.mv("baselines", "references")
    Screens.compare(options, references: "references")
    image[1, 1] = 0xffffffff
    image.save("output/ios/models.png")
    Screens.record(options)
    Screens.compare(options)
    expect_failure("changed 1 pixels") { Screens.compare(options, references: "references") }
    FileUtils.rm_rf("baselines")
    FileUtils.mv("references", "baselines")
    expect_failure("changed 1 pixels") { Screens.compare(options) }
    raise unless ChunkyPNG::Image.from_file("output/diffs/ios/models.png")[1, 1] == 0xff00ffff
    ChunkyPNG::Image.new(3, 2).save("output/ios/models.png")
    expect_failure("dimensions") { Screens.compare(options) }
  end
end
puts "Version changes and screenshot comparisons passed"
