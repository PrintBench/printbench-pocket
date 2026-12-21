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

require_relative "check_versions"

Dir.mktmpdir do |root|
  Dir.chdir(root) do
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
